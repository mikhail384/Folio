package ru.folio.notes;

import android.content.*;
import android.graphics.*;
import android.graphics.pdf.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.AtomicFile;
import android.util.LruCache;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import org.json.*;

public final class NotebookStore {
    private static final int PDF_CACHE_KB=96*1024;
    private static final long PDF_RASTER_MAX_PIXELS=16_000_000L;
    private static final Object PDF_FILE_CACHE_LOCK=new Object();
    // Pre-allocated fallback: reporting an exhausted heap must not require another successful allocation.
    private static final IOException SAVE_MEMORY_FAILURE=new IOException("Недостаточно памяти для сохранения документа");
    private static IOException saveMemoryFailure(OutOfMemoryError error){
        try{return new IOException(SAVE_MEMORY_FAILURE.getMessage(),error);}
        catch(OutOfMemoryError exhausted){return SAVE_MEMORY_FAILURE;}
    }
    private static final LruCache<String,PdfPageRaster> PDF_PAGE_CACHE=new LruCache<String,PdfPageRaster>(PDF_CACHE_KB){
        @Override protected int sizeOf(String key,PdfPageRaster value){return Math.max(1,value.bitmap.getAllocationByteCount()/1024);}
    };
    private static final class PdfPageRaster {
        final String fingerprint;final int width,height;final Bitmap bitmap;
        PdfPageRaster(String fingerprint,int w,int h,Bitmap image){this.fingerprint=fingerprint;width=w;height=h;bitmap=image;}
    }
    private static final class PdfTeeOutputStream extends OutputStream {
        final OutputStream target,cache;boolean cacheFailed;
        PdfTeeOutputStream(OutputStream target,OutputStream cache){this.target=target;this.cache=cache;}
        @Override public void write(int value)throws IOException{target.write(value);if(!cacheFailed)try{cache.write(value);}catch(IOException e){cacheFailed=true;}}
        @Override public void write(byte[] data,int offset,int length)throws IOException{target.write(data,offset,length);if(!cacheFailed)try{cache.write(data,offset,length);}catch(IOException e){cacheFailed=true;}}
        @Override public void flush()throws IOException{target.flush();if(!cacheFailed)try{cache.flush();}catch(IOException e){cacheFailed=true;}}
    }
    final Context context;
    final File root,assets;
    final NotebookNames names;
    final ExecutorService io=Executors.newSingleThreadExecutor();
    private static final FolioSaveSafety PROCESS_SAVE_SAFETY=new FolioSaveSafety();
    final FolioSaveSafety saveSafety=PROCESS_SAVE_SAFETY;
    private static final ConcurrentHashMap<String,Object> FILE_LOCKS=new ConcurrentHashMap<>();
    private static Object fileLock(File f){return FILE_LOCKS.computeIfAbsent(f.getAbsolutePath(),k->new Object());}
    NotebookStore(Context c){context=c;root=new File(c.getFilesDir(),"notebooks");assets=new File(c.getFilesDir(),"assets");root.mkdirs();assets.mkdirs();names=new NotebookNames(root);}
    private static byte[] read(InputStream in,long max)throws IOException{return FolioStreams.readBounded(in,max);}
    public ArrayList<Ink.Doc> load(){return loadSelected(null);}
    ArrayList<String> learningIds(SharedPreferences prefs){ArrayList<String> ids=new ArrayList<>();File[] files=root.listFiles((d,n)->n.endsWith(".json"));if(files!=null)for(File f:files){String id=f.getName().substring(0,f.getName().length()-5);try{if(AiLearningPermissions.allowed(prefs,id))ids.add(id);}catch(IllegalArgumentException ignored){}}return ids;}
    Ink.Doc loadForLearning(String id,SharedPreferences prefs){
        if(!AiLearningPermissions.allowed(prefs,id))return null;File path=new File(root,id+".json");
        synchronized(fileLock(path)){if(!AiLearningPermissions.allowed(prefs,id))return null;try(InputStream in=new AtomicFile(path).openRead()){Ink.Doc doc=Ink.Doc.parse(new JSONObject(new String(read(in,100L*1024*1024),StandardCharsets.UTF_8)));doc.id=id;return AiLearningPermissions.allowed(prefs,id)?doc:null;}catch(Exception failure){android.util.Log.e("Folio","Notebook unreadable",failure);return null;}}
    }
    private ArrayList<Ink.Doc> loadSelected(SharedPreferences prefs){ArrayList<Ink.Doc> list=new ArrayList<>();File[] files=root.listFiles((d,n)->n.endsWith(".json"));if(files!=null)for(File f:files){String id=f.getName().substring(0,f.getName().length()-5);try{if(prefs!=null&&!AiLearningPermissions.allowed(prefs,id))continue;synchronized(fileLock(f)){if(prefs!=null&&!AiLearningPermissions.allowed(prefs,id))continue;try(InputStream in=new AtomicFile(f).openRead()){Ink.Doc d=Ink.Doc.parse(new JSONObject(new String(read(in,100L*1024*1024),StandardCharsets.UTF_8)));d.id=id;if(prefs==null||AiLearningPermissions.allowed(prefs,id))list.add(d);}}}catch(Exception e){android.util.Log.e("Folio","Notebook unreadable",e);}}list.sort((a,b)->Long.compare(b.modified,a.modified));return list;}
    public void write(Ink.Doc d)throws Exception{File path=new File(root,d.id+".json");synchronized(fileLock(path)){AtomicFile file=new AtomicFile(path);FileOutputStream out=null;try{out=file.startWrite();FolioStreams.writeDocument(d,out);file.finishWrite(out);}catch(Exception|Error e){if(out!=null)file.failWrite(out);throw e;}}}
    void enqueueWrite(Ink.Doc snapshot,java.util.function.Consumer<Exception> completed){
        String id=snapshot.id;long ticket=saveSafety.begin(id);boolean named=false;
        try{names.beginSave(id);named=true;io.execute(()->{Exception failure=null;boolean success=false;
            try{write(snapshot);success=true;}catch(Exception e){failure=e;}
            // AtomicFile has already rolled back and the file monitor has unwound.
            // Report only a recoverable allocation failure, not other fatal Errors.
            catch(OutOfMemoryError exhausted){failure=saveMemoryFailure(exhausted);}
            finally{saveSafety.finish(id,ticket,success);names.endSave(id);}
            completed.accept(failure);
        });}
        catch(RuntimeException|OutOfMemoryError e){saveSafety.finish(id,ticket,false);if(named)names.endSave(id);throw e;}
    }
    public void delete(Ink.Doc d){File path=new File(root,d.id+".json");synchronized(fileLock(path)){new AtomicFile(path).delete();}}
    public File asset(String name)throws IOException{if(!name.matches("[a-zA-Z0-9_-]+\\.(png|jpg|pdf|m4a)"))throw new IOException("Недопустимый ресурс");return new File(assets,name);}
    public Bitmap bitmap(String name,int max)throws IOException {BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(asset(name).toString(),bounds);if(bounds.outWidth<=0||bounds.outHeight<=0)throw new IOException("Не удалось открыть изображение");BitmapFactory.Options o=new BitmapFactory.Options();int sample=1;while(bounds.outWidth/sample>max||bounds.outHeight/sample>max)sample*=2;o.inSampleSize=sample;Bitmap b=BitmapFactory.decodeFile(asset(name).toString(),o);if(b==null)throw new IOException("Не удалось открыть изображение");return b;}
    public String addBitmap(Bitmap bitmap)throws IOException{String name=Ink.id()+".png";File destination=asset(name);boolean complete=false;try{try(OutputStream out=new BufferedOutputStream(new FileOutputStream(destination),FolioStreams.BUFFER_BYTES)){if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("Не удалось сохранить изображение");}complete=true;return name;}finally{if(!complete)destination.delete();}}
    public Ink.Doc importFile(Uri uri,String mime,String name)throws Exception{
        if(name.toLowerCase(Locale.ROOT).endsWith(".folio")||name.toLowerCase(Locale.ROOT).endsWith(".zip"))return importArchive(uri);
        Ink.Doc d=new Ink.Doc();d.title=name.replaceFirst("\\.[^.]+$","");d.pages.clear();
        ArrayList<File> created=new ArrayList<>();
        try{if("application/pdf".equals(mime)||name.toLowerCase(Locale.ROOT).endsWith(".pdf")){
            File temp=new File(context.getCacheDir(),Ink.id()+".pdf");
            try{try(InputStream in=context.getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(temp)){if(in==null)throw new IOException("Файл недоступен");FolioStreams.copyBounded(in,out,250L*1024*1024,new byte[FolioStreams.BUFFER_BYTES]);}
                try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(temp,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer pdf=new PdfRenderer(fd)){
                    if(pdf.getPageCount()>500)throw new IOException("Импортируйте PDF частями до 500 страниц");
                    for(int i=0;i<pdf.getPageCount();i++)try(PdfRenderer.Page page=pdf.openPage(i)){
                        float factor=Math.min(2.5f,2000f/Math.max(page.getWidth(),page.getHeight()));int w=Math.max(1,(int)(page.getWidth()*factor)),h=Math.max(1,(int)(page.getHeight()*factor));
                        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);try{b.eraseColor(Color.WHITE);page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        Ink.Page p=new Ink.Page();p.infinite=false;p.width=1200;p.height=1200f*h/w;p.pattern="blank";p.background=addBitmap(b);created.add(asset(p.background));d.pages.add(p);}finally{b.recycle();}
                    }
                }
            }finally{temp.delete();}
        }else if(mime!=null&&mime.startsWith("image/")){
            File temp=new File(context.getCacheDir(),Ink.id()+".img");try{
                try(InputStream in=context.getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(temp)){if(in==null)throw new IOException("Файл недоступен");FolioStreams.copyBounded(in,out,80L*1024*1024,new byte[FolioStreams.BUFFER_BYTES]);}
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(temp.toString(),bounds);if(bounds.outWidth<=0)throw new IOException("Неподдерживаемое изображение");
                BitmapFactory.Options o=new BitmapFactory.Options();o.inSampleSize=1;while(Math.max(bounds.outWidth,bounds.outHeight)/o.inSampleSize>2400)o.inSampleSize*=2;
                Bitmap b=BitmapFactory.decodeFile(temp.toString(),o);if(b==null)throw new IOException("Изображение повреждено");try{Ink.Page p=new Ink.Page();p.infinite=false;p.pattern="blank";p.width=1200;p.height=1200f*b.getHeight()/b.getWidth();p.background=addBitmap(b);created.add(asset(p.background));d.pages.add(p);}finally{b.recycle();}
            }finally{temp.delete();}
        }else throw new IOException("Поддерживаются PDF, изображения и .folio");
        if(d.pages.isEmpty())throw new IOException("В документе нет страниц");write(d);return d;}catch(Exception|Error failure){for(File f:created)f.delete();throw failure;}
    }
    public void exportArchive(Ink.Doc doc,OutputStream output)throws Exception{FolioStreams.exportArchive(doc,output,this::asset);}
    private Ink.Doc importArchive(Uri uri)throws Exception{
        HashMap<String,String> renames=new HashMap<>();ArrayList<File> created=new ArrayList<>();Ink.Doc doc=null;long total=0;
        try{
            InputStream input=context.getContentResolver().openInputStream(uri);
            if(input==null)throw new IOException("Файл недоступен");
            try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(input,FolioStreams.BUFFER_BYTES))){
            ZipEntry e;int count=0;byte[] buffer=new byte[FolioStreams.BUFFER_BYTES];while((e=zip.getNextEntry())!=null){if(++count>2500)throw new IOException("Слишком много файлов в архиве");
                long limit=Math.min(100L*1024*1024,350L*1024*1024-total);
                if(e.isDirectory()){
                    // Valid ZIP directory entries have no content. Do not silently inflate an unbounded payload.
                    FolioStreams.copyBounded(zip,new OutputStream(){@Override public void write(int ignored){}},0,buffer);continue;
                }
                if(e.getName().equals("document.json")){if(doc!=null)throw new IOException("Повторный документ в архиве");byte[] data=FolioStreams.readBounded(zip,limit);total+=data.length;doc=Ink.Doc.parse(new JSONObject(new String(data,StandardCharsets.UTF_8)));}
                else if(e.getName().matches("assets/[a-zA-Z0-9_-]+\\.(png|jpg|m4a)")){String old=e.getName().substring(7);if(renames.containsKey(old))throw new IOException("Повторный ресурс");String n=Ink.id()+old.substring(old.lastIndexOf('.'));File f=asset(n);created.add(f);try(FileOutputStream out=new FileOutputStream(f)){total+=FolioStreams.copyBounded(zip,out,limit,buffer);}renames.put(old,n);}
                else throw new IOException("Неожиданный файл в архиве");
            }}
            if(doc==null)throw new IOException("В архиве нет document.json");for(Ink.Page p:doc.pages)if(!p.background.isEmpty()){String n=renames.get(p.background);if(n==null)throw new IOException("Отсутствует изображение страницы");p.background=n;}
            for(Ink.Audio audio:doc.audio){String name=renames.get(audio.file);if(name==null)throw new IOException("Отсутствует аудиозапись");audio.file=name;}doc.id=Ink.id();doc.folder="";doc.modified=System.currentTimeMillis();write(doc);return doc;
        }catch(Exception|Error e){for(File f:created)f.delete();throw e;}
    }
    public void exportPdf(Ink.Doc doc,OutputStream out)throws Exception{
        synchronized(PDF_FILE_CACHE_LOCK){
            String[] fingerprints=new String[doc.pages.size()];PdfExportFingerprint keys=new PdfExportFingerprint(this::asset);
            for(int i=0;i<doc.pages.size();i++)fingerprints[i]=keys.page(doc.pages.get(i));
            File cache=new File(context.getCacheDir(),"folio-pdf-"+PdfExportFingerprint.document(fingerprints)+".pdf");
            if(cache.isFile()&&cache.length()>0){copyPdf(cache,out);return;}
            File temporary=new File(cache.getPath()+".tmp");temporary.delete();FileOutputStream cachedOut;
            try{cachedOut=new FileOutputStream(temporary);}catch(IOException unavailable){temporary.delete();writePdf(doc,fingerprints,out);return;}
            PdfTeeOutputStream tee=new PdfTeeOutputStream(out,cachedOut);
            try{writePdf(doc,fingerprints,tee);tee.flush();}catch(Exception|Error failure){try{cachedOut.close();}catch(IOException ignored){}temporary.delete();throw failure;}
            try{cachedOut.close();}catch(IOException unavailable){temporary.delete();return;}
            if(tee.cacheFailed){temporary.delete();return;}
            cache.delete();if(!temporary.renameTo(cache)){temporary.delete();return;}prunePdfFiles(cache);
        }
    }
    private PdfPageRaster pdfRaster(Ink.Page page,String fingerprint)throws Exception{
        String key=page.id;
        synchronized(PDF_PAGE_CACHE){PdfPageRaster cached=PDF_PAGE_CACHE.get(key);if(cached!=null&&cached.fingerprint.equals(fingerprint))return cached;}
        float[] bounds=CanvasViewport.exportBounds(page);float width=bounds[2]-bounds[0],height=bounds[3]-bounds[1];
        float scale=page.infinite?600/Math.max(width,height):600/width;int pdfWidth=page.infinite?Math.max(100,Math.round(width*scale)):600,pdfHeight=Math.max(100,Math.round(height*scale));
        float density=Math.min(2f,(float)Math.sqrt(PDF_RASTER_MAX_PIXELS/Math.max(1d,(double)pdfWidth*pdfHeight)));
        int rasterWidth=Math.max(1,Math.round(pdfWidth*density)),rasterHeight=Math.max(1,Math.round(pdfHeight*density));
        Bitmap raster=Bitmap.createBitmap(rasterWidth,rasterHeight,Bitmap.Config.ARGB_8888);Bitmap background=null;InkRenderer.Prepared prepared=new InkRenderer.Prepared();
        try{
            Canvas canvas=new Canvas(raster);canvas.drawColor(page.paper);
            canvas.translate((rasterWidth-width*scale*density)/2,(rasterHeight-height*scale*density)/2);canvas.scale(scale*density,scale*density);canvas.translate(-bounds[0],-bounds[1]);
            background=page.background.isEmpty()?null:bitmap(page.background,2400);
            if(page.infinite)InkRenderer.region(canvas,page,background,page.strokes,Collections.emptySet(),bounds[0],bounds[1],bounds[2],bounds[3],scale,prepared);
            else InkRenderer.page(canvas,page,background,Collections.emptySet(),prepared);
        }catch(Exception|Error failure){raster.recycle();throw failure;}
        finally{prepared.clear();if(background!=null)background.recycle();}
        PdfPageRaster result=new PdfPageRaster(fingerprint,pdfWidth,pdfHeight,raster);
        synchronized(PDF_PAGE_CACHE){PDF_PAGE_CACHE.put(key,result);}
        return result;
    }
    private void writePdf(Ink.Doc doc,String[] fingerprints,OutputStream output)throws Exception{
        PdfDocument pdf=new PdfDocument();Paint imagePaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        try{for(int i=0;i<doc.pages.size();i++){PdfPageRaster raster=pdfRaster(doc.pages.get(i),fingerprints[i]);PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(raster.width,raster.height,i+1).create());page.getCanvas().drawBitmap(raster.bitmap,null,new Rect(0,0,raster.width,raster.height),imagePaint);pdf.finishPage(page);}pdf.writeTo(output);}finally{pdf.close();}
    }
    private static void copyPdf(File source,OutputStream output)throws IOException{try(InputStream input=new FileInputStream(source)){byte[] buffer=new byte[65536];int n;while((n=input.read(buffer))!=-1)output.write(buffer,0,n);}}
    private void prunePdfFiles(File keep){File[] files=context.getCacheDir().listFiles((dir,name)->name.startsWith("folio-pdf-")&&name.endsWith(".pdf"));if(files!=null)for(File file:files)if(!file.equals(keep))file.delete();}
    public void exportPng(Ink.Page p,OutputStream out)throws Exception{float[] bounds=CanvasViewport.exportBounds(p);float width=bounds[2]-bounds[0],height=bounds[3]-bounds[1],scale=Math.min(1.5f,2400f/Math.max(width,height));Bitmap image=Bitmap.createBitmap(Math.max(1,(int)Math.ceil(width*scale)),Math.max(1,(int)Math.ceil(height*scale)),Bitmap.Config.ARGB_8888);Bitmap bg=null;InkRenderer.Prepared prepared=new InkRenderer.Prepared();try{Canvas c=new Canvas(image);c.drawColor(p.paper);c.scale(scale,scale);c.translate(-bounds[0],-bounds[1]);bg=p.background.isEmpty()?null:bitmap(p.background,2400);if(p.infinite)InkRenderer.region(c,p,bg,p.strokes,Collections.emptySet(),bounds[0],bounds[1],bounds[2],bounds[3],scale,prepared);else InkRenderer.page(c,p,bg,Collections.emptySet(),prepared);OutputStream buffered=new BufferedOutputStream(out,FolioStreams.BUFFER_BYTES);if(!image.compress(Bitmap.CompressFormat.PNG,100,buffered))throw new IOException("Ошибка PNG");buffered.flush();}finally{prepared.clear();if(bg!=null)bg.recycle();image.recycle();}}
}
