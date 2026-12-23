package ru.folio.notes;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Focused native checks; temporary documents/assets are owned and removed by this test. */
public final class EnhancementTests extends Instrumentation {
    int assertions;NotebookStore store;File qa;MainActivity activity;Ink.Doc originalDoc;boolean temporaryUi,exportOnly,exportBaseline,saveOomOnly,pdfRoundtripOnly;String cacheObservation="";
    void check(boolean yes,String label){if(!yes)throw new AssertionError(label);assertions++;}
    Ink.Stroke line(String tool,int color,float width,float y,int points){Ink.Stroke s=new Ink.Stroke();s.tool=tool;s.color=color;s.width=width;for(int i=0;i<points;i++)s.points.add(new Ink.Pt(30+840f*i/Math.max(1,points-1),y,.8f,.4f,.3f));return s;}
    Bitmap render(Ink.Stroke s,boolean prepared){Bitmap b=Bitmap.createBitmap(920,220,Bitmap.Config.ARGB_8888);InkRenderer.stroke(new Canvas(b),s,prepared?new InkRenderer.Prepared():null);return b;}
    void save(Bitmap bitmap,String name)throws IOException{try(OutputStream out=new FileOutputStream(new File(qa,name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}}
    void infiniteLassoBands(NotesView view)throws Exception{
        Ink.Doc doc=new Ink.Doc();Ink.Page page=doc.page();page.infinite=true;page.pattern="blank";page.width=920;page.height=220;Ink.Layer foreground=new Ink.Layer();foreground.id="foreground";page.layers.add(foreground);
        Ink.Stroke selected=line("pen",Color.RED,60,110,250),overlay=line("marker",Color.BLUE,50,110,250);for(int i=0;i<overlay.points.size();i++)overlay.points.set(i,new Ink.Pt(150+500f*i/(overlay.points.size()-1),110,.8f,.4f,.3f));overlay.layer=foreground.id;page.strokes.add(selected);page.strokes.add(overlay);page.order();
        main(()->{view.open(doc);view.layout(0,0,920,220);view.fit=view.zoom=1;view.tx=view.ty=0;view.selection.clear();view.selection.add(selected);view.moving=true;view.moveDx=20;view.moveDy=0;view.selectionTransform=0;view.prepareMoveLayers();});
        boolean ready=false;for(int i=0;i<50&&!ready;i++){SystemClock.sleep(40);final boolean[] value={false};main(()->value[0]=view.movePreviewReady()&&!view.movePreviewPending);ready=value[0];}
        check(ready,"infinite-canvas lasso raster bands finish asynchronously");if(!ready)return;
        Bitmap actual=Bitmap.createBitmap(920,220,Bitmap.Config.ARGB_8888),expected=Bitmap.createBitmap(920,220,Bitmap.Config.ARGB_8888);Canvas composed=new Canvas(actual),reference=new Canvas(expected);Paint paint=new Paint(3);
        main(()->{composed.drawBitmap(view.moveBands.get(0),null,new RectF(0,0,920,220),paint);view.drawMoveComposition(composed,0,0,920,220,paint);reference.drawColor(page.paper);InkRenderer.paperRegion(reference,page,null,0,0,920,220,1);reference.save();reference.translate(20,0);InkRenderer.stroke(reference,selected);reference.restore();InkRenderer.stroke(reference,overlay);});
        int mismatches=0;for(int y=0;y<220;y++)for(int x=0;x<920;x++){int a=actual.getPixel(x,y),b=expected.getPixel(x,y);if(Math.abs(Color.alpha(a)-Color.alpha(b))>1||Math.abs(Color.red(a)-Color.red(b))>1||Math.abs(Color.green(a)-Color.green(b))>1||Math.abs(Color.blue(a)-Color.blue(b))>1)mismatches++;}
        check(mismatches<8,"infinite lasso preview keeps moved ink below the foreground layer; differing pixels="+mismatches);actual.recycle();expected.recycle();main(()->{view.moving=false;view.selection.clear();view.releaseMovePreview();if(view.moveRenderer!=null){view.moveRenderer.shutdownNow();view.moveRenderer=null;}});
    }
    Bitmap renderPdfFile(File file)throws Exception{
        try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);android.graphics.pdf.PdfRenderer reader=new android.graphics.pdf.PdfRenderer(fd);android.graphics.pdf.PdfRenderer.Page page=reader.openPage(0)){
            Bitmap result=Bitmap.createBitmap(page.getWidth(),page.getHeight(),Bitmap.Config.ARGB_8888);try{result.eraseColor(Color.WHITE);page.render(result,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return result;}catch(Exception|Error failure){result.recycle();throw failure;}
        }
    }
    void exportCacheRegression()throws Exception{
        Ink.Doc doc=new Ink.Doc();Ink.Page p=doc.page();p.infinite=false;p.width=600;p.height=300;p.pattern="blank";p.paper=Color.WHITE;
        Ink.Stroke stroke=new Ink.Stroke();stroke.tool="pen";stroke.color=Color.RED;stroke.width=14;
        for(int i=0;i<8;i++)stroke.points.add(new Ink.Pt(50+i*65,80,1,0,0));p.strokes.add(stroke);
        File first=new File(qa,"qa-cache-first.pdf"),repeat=new File(qa,"qa-cache-repeat.pdf"),changed=new File(qa,"qa-cache-changed.pdf");
        Bitmap before=null,after=null;
        try{
            try(OutputStream out=new FileOutputStream(first)){store.exportPdf(doc,out);}
            before=renderPdfFile(first);Ink.Pt old=stroke.points.get(1);stroke.points.set(1,new Ink.Pt(old.x,200,old.p,old.tilt,old.angle,old.azimuth));
            // Export immediately after edit: a different-object export here would evict the stale baseline cache.
            try(OutputStream out=new FileOutputStream(changed)){store.exportPdf(doc,out);}
            after=renderPdfFile(changed);int x=(int)old.x,y=200;
            boolean changedPixel=Color.green(before.getPixel(x,y))>230&&Color.red(after.getPixel(x,y))>200&&Color.green(after.getPixel(x,y))<80;
            Ink.Doc independent=Ink.Doc.parse(doc.json());
            try(OutputStream out=new FileOutputStream(repeat)){store.exportPdf(independent,out);}
            boolean repeatBytes=Arrays.equals(java.nio.file.Files.readAllBytes(changed.toPath()),java.nio.file.Files.readAllBytes(repeat.toPath()));
            cacheObservation="PDF cache: middle point edit rendered="+changedPixel+", same-content independent object byte-identical="+repeatBytes+"\n";
            if(!exportBaseline){check(changedPixel,"middle point replacement forces actual PDF rerender (not stale old cache)");check(repeatBytes,"PDF repeated export reuses identical bytes for same geometry with different identities");}
        }finally{if(before!=null)before.recycle();if(after!=null)after.recycle();first.delete();repeat.delete();changed.delete();}
    }
    Ink.Doc stressDocument(int count){
        Ink.Doc doc=new Ink.Doc();doc.pages.clear();
        for(int p=0;p<5;p++){
            Ink.Page page=new Ink.Page();page.infinite=false;page.width=600;page.height=360;page.pattern="blank";page.layers.clear();
            for(int i=0;i<64;i++){Ink.Layer layer=new Ink.Layer();layer.id="layer-"+i;layer.visible=i%11!=0;page.layers.add(layer);}page.activeLayer="layer-1";doc.pages.add(page);
            for(int i=p;i<count;i+=5){Ink.Stroke stroke=new Ink.Stroke();stroke.tool=i%8==0?"marker":"pen";stroke.layer="layer-"+(i%64);stroke.action="stress-"+i;stroke.color=0xff375a83;stroke.width=stroke.tool.equals("marker")?8:2;for(int n=0;n<12;n++)stroke.points.add(new Ink.Pt(10+(i%105)*5+n*.4f,10+(i%60)*5+n*.9f,.6f,.2f,.4f,.7f));if(i%249==0)stroke.cuts.add(new Ink.Cut(50,60,8,90,110));page.strokes.add(stroke);}page.order();
        }
        return doc;
    }
    void originalArchive(Ink.Doc doc,File target)throws Exception{
        try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(target))){zip.setLevel(Deflater.BEST_SPEED);zip.putNextEntry(new ZipEntry("document.json"));Writer writer=new OutputStreamWriter(zip,java.nio.charset.StandardCharsets.UTF_8);InkJsonWriter.write(doc,writer);writer.flush();zip.closeEntry();
            HashSet<String> names=new HashSet<>();for(Ink.Page page:doc.pages)if(!page.background.isEmpty())names.add(page.background);for(Ink.Audio audio:doc.audio)names.add(audio.file);
            for(String name:names){zip.putNextEntry(new ZipEntry("assets/"+name));try(InputStream input=new FileInputStream(store.asset(name))){byte[] buffer=new byte[32768];int n;while((n=input.read(buffer))!=-1)zip.write(buffer,0,n);}zip.closeEntry();}
        }
    }
    long exportArchiveTime(Ink.Doc doc,File file,boolean baseline)throws Exception{
        long start=SystemClock.elapsedRealtimeNanos();if(baseline)originalArchive(doc,file);else try(OutputStream output=new FileOutputStream(file)){store.exportArchive(doc,output);}return (SystemClock.elapsedRealtimeNanos()-start)/1000000;
    }
    String exportStress()throws Exception{
        StringBuilder report=new StringBuilder();File directory=new File(qa,"export-perf-"+Ink.id());directory.mkdirs();String background=null;Bitmap bitmap=null;
        try{
            bitmap=Bitmap.createBitmap(800,800,Bitmap.Config.ARGB_8888);Random random=new Random(51);int[] colors=new int[800*800];for(int i=0;i<colors.length;i++)colors[i]=random.nextInt()|0xff000000;bitmap.setPixels(colors,0,800,0,0,800,800);background=store.addBitmap(bitmap);bitmap.recycle();bitmap=null;
            for(int count:new int[]{10000,50000}){Ink.Doc doc=stressDocument(count);doc.pages.get(1).background=background;File first=new File(directory,"before.folio"),second=new File(directory,"after.folio");
                // Warm both paths; alternate timing order during three measured native Android runs.
                exportArchiveTime(doc,first,true);exportArchiveTime(doc,second,false);ArrayList<Long> old=new ArrayList<>(),next=new ArrayList<>();
                for(int n=0;n<3;n++){if((n&1)==0){old.add(exportArchiveTime(doc,first,true));next.add(exportArchiveTime(doc,second,false));}else{next.add(exportArchiveTime(doc,second,false));old.add(exportArchiveTime(doc,first,true));}}Collections.sort(old);Collections.sort(next);
                try(ZipFile a=new ZipFile(first);ZipFile b=new ZipFile(second)){check(a.size()==b.size()&&a.size()==2,"native archive resource deduplicated");for(Enumeration<? extends ZipEntry> it=a.entries();it.hasMoreElements();){ZipEntry entry=it.nextElement(),other=b.getEntry(entry.getName());check(other!=null&&entry.getSize()==other.getSize()&&entry.getCrc()==other.getCrc(),"native archive retains bytes and CRC: "+entry.getName());}}
                report.append(count).append(" strokes / 5 pages / 64 layers: native archive median baseline=").append(old.get(1)).append(" ms, production=").append(next.get(1)).append(" ms; ZIP before=").append(first.length()).append(" after=").append(second.length()).append('\n');
                if(count==10000){File png=new File(directory,"large.png"),pdf=new File(directory,"large.pdf"),repeat=new File(directory,"repeat.pdf");long start=SystemClock.elapsedRealtimeNanos();try(OutputStream out=new FileOutputStream(png)){store.exportPng(doc.page(),out);}long pngMs=(SystemClock.elapsedRealtimeNanos()-start)/1000000;
                    start=SystemClock.elapsedRealtimeNanos();try(OutputStream out=new FileOutputStream(pdf)){store.exportPdf(doc,out);}long pdfMs=(SystemClock.elapsedRealtimeNanos()-start)/1000000;
                    start=SystemClock.elapsedRealtimeNanos();try(OutputStream out=new FileOutputStream(repeat)){store.exportPdf(doc,out);}long cachedMs=(SystemClock.elapsedRealtimeNanos()-start)/1000000;
                    Bitmap checkImage=BitmapFactory.decodeFile(png.toString());check(checkImage!=null&&checkImage.getWidth()>0&&checkImage.getHeight()>0,"native large PNG decodes");if(checkImage!=null)checkImage.recycle();
                    try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);android.graphics.pdf.PdfRenderer reader=new android.graphics.pdf.PdfRenderer(fd)){check(reader.getPageCount()==5,"native large PDF includes all pages");}
                    check(Arrays.equals(java.nio.file.Files.readAllBytes(pdf.toPath()),java.nio.file.Files.readAllBytes(repeat.toPath())),"native cached PDF byte-identical");
                    report.append("10000 strokes: PNG first page=").append(pngMs).append(" ms, PDF all 5 pages=").append(pdfMs).append(" ms, repeated cached PDF=").append(cachedMs).append(" ms\n");
                }
            }
        }finally{if(bitmap!=null)bitmap.recycle();if(background!=null)store.asset(background).delete();File[] files=directory.listFiles();if(files!=null)for(File file:files)file.delete();directory.delete();}
        return report.toString();
    }
    Ink.Doc failedSave(Ink.Doc source){
        Ink.Doc poisoned=source.copy();char[] largeTitle=new char[100000];Arrays.fill(largeTitle,'x');poisoned.title=new String(largeTitle);
        poisoned.pages=new ArrayList<Ink.Page>(source.pages){@Override public Ink.Page get(int index){throw new OutOfMemoryError("synthetic save OOM after JSON prefix write");}};
        return poisoned;
    }
    void saveOomRegression()throws Exception{
        Ink.Doc original=new Ink.Doc();original.title="before injected allocation failure";
        Ink.Doc absent=new Ink.Doc();absent.title="fresh QA title "+Ink.id();
        File destination=new File(store.root,original.id+".json");File absentFile=new File(store.root,absent.id+".json");
        try{
            store.write(original);byte[] previous=java.nio.file.Files.readAllBytes(destination.toPath());
            Ink.Doc next=original.copy();next.title="after recovery";
            java.util.concurrent.CountDownLatch completed=new java.util.concurrent.CountDownLatch(2);
            java.util.concurrent.atomic.AtomicReference<Exception> oomFailure=new java.util.concurrent.atomic.AtomicReference<>(),nextFailure=new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicReference<byte[]> rolledBack=new java.util.concurrent.atomic.AtomicReference<>();java.util.List<Integer> sequence=Collections.synchronizedList(new ArrayList<>());
            store.enqueueWrite(failedSave(original),failure->{oomFailure.set(failure);try{rolledBack.set(java.nio.file.Files.readAllBytes(destination.toPath()));}catch(IOException ignored){}sequence.add(1);completed.countDown();});
            store.enqueueWrite(next,failure->{nextFailure.set(failure);sequence.add(2);completed.countDown();});
            check(completed.await(10,java.util.concurrent.TimeUnit.SECONDS),"OOM and subsequent valid save callbacks both delivered");
            check(oomFailure.get()!=null&&oomFailure.get().getCause() instanceof OutOfMemoryError,"OOM reported as recoverable write failure, not success");
            check(Arrays.equals(previous,rolledBack.get()),"AtomicFile preserved the prior committed bytes after OOM");
            check(sequence.equals(Arrays.asList(1,2)),"FIFO callback ordering preserved");check(nextFailure.get()==null,"subsequent save on same notebook succeeded");
            String persisted=new String(java.nio.file.Files.readAllBytes(destination.toPath()),java.nio.charset.StandardCharsets.UTF_8);check(new org.json.JSONObject(persisted).getString("title").equals(next.title),"latest revision reached storage after transient OOM");
            check(!new File(destination.getPath()+".new").exists(),"no abandoned AtomicFile temporary output");
            // A failed first save must release the pending title reservation as well as the file monitor.
            java.util.concurrent.CountDownLatch first=new java.util.concurrent.CountDownLatch(1);java.util.concurrent.atomic.AtomicReference<Exception> firstFailure=new java.util.concurrent.atomic.AtomicReference<>();
            store.enqueueWrite(failedSave(absent),failure->{firstFailure.set(failure);first.countDown();});
            check(first.await(10,java.util.concurrent.TimeUnit.SECONDS)&&firstFailure.get()!=null,"first-ever failed save callback delivered");
            check(!absentFile.exists()&&!new File(absentFile.getPath()+".new").exists(),"failed first save leaves no document or temporary output");
            Map<String,String> titles=Collections.singletonMap(absent.id,absent.title);check(store.names.inLibrary(absent.title,titles,null,new Date()).equals(absent.title),"failed save releases pending notebook title reservation");
            java.util.concurrent.CountDownLatch retry=new java.util.concurrent.CountDownLatch(1);java.util.concurrent.atomic.AtomicReference<Exception> retryFailure=new java.util.concurrent.atomic.AtomicReference<>();
            store.enqueueWrite(absent,failure->{retryFailure.set(failure);retry.countDown();});check(retry.await(10,java.util.concurrent.TimeUnit.SECONDS)&&retryFailure.get()==null&&absentFile.isFile(),"same previously absent notebook can save after OOM");
        }finally{store.io.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);store.delete(original);store.delete(absent);}
    }
    /** Genuine Android PDF import/export through the same NotebookStore and DocumentsProvider APIs as the UI. */
    final class PdfRoundTrip {
        final Context context=getTargetContext();final ContentResolver resolver=context.getContentResolver();
        final File providerDir=new File(context.getCacheDir(),"backup-provider-qa");
        final ArrayList<Ink.Doc> documents=new ArrayList<>();final ArrayList<Uri> ownedUris=new ArrayList<>();
        final StringBuilder report=new StringBuilder();
        final int[] swatches={0xffbe302b,0xff237844,0xff2358c1,0xff9a32a0,0xffbb7300,0xff237e85};
        final int[][] ordinary={{600,800},{900,450},{420,420},{300,1600},{480,720}};
        final String prefix="pdf-roundtrip-"+Ink.id();
        final class Fixture {final Uri uri;final File file;Fixture(Uri uri,File file){this.uri=uri;this.file=file;}}
        final class HeapWatch implements AutoCloseable {
            volatile boolean active=true;volatile long maxJava,maxNative;final long start=SystemClock.elapsedRealtimeNanos();final Thread worker;
            HeapWatch(){sample();worker=new Thread(()->{while(active){sample();SystemClock.sleep(40);}},"folio-pdf-qa-memory");worker.setDaemon(true);worker.start();}
            void sample(){Runtime rt=Runtime.getRuntime();maxJava=Math.max(maxJava,rt.totalMemory()-rt.freeMemory());maxNative=Math.max(maxNative,Debug.getNativeHeapAllocatedSize());}
            void finish(String label,long bytes){close();report.append(label).append(": ").append((SystemClock.elapsedRealtimeNanos()-start)/1000000).append(" ms, ").append(bytes).append(" bytes, sampled heap peaks Java=").append(maxJava/(1024*1024)).append(" MiB native=").append(maxNative/(1024*1024)).append(" MiB\n");}
            @Override public void close(){active=false;try{worker.join(1000);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}sample();}
        }
        Fixture fixture(String name)throws Exception{
            Uri parent=android.provider.DocumentsContract.buildDocumentUri(BackupTestProvider.AUTHORITY,"root");Uri uri=android.provider.DocumentsContract.createDocument(resolver,parent,"application/pdf",prefix+"-"+name+".pdf");
            check(uri!=null&&"content".equals(uri.getScheme()),"test DocumentsProvider creates actual content URI");ownedUris.add(uri);
            String documentId=android.provider.DocumentsContract.getDocumentId(uri);return new Fixture(uri,new File(providerDir,documentId));
        }
        OutputStream output(Fixture f)throws IOException{OutputStream out=resolver.openOutputStream(f.uri,"wt");if(out==null)throw new IOException("missing provider output");return out;}
        int swatch(int index){return swatches[index%swatches.length];}
        void make(Fixture f,int[][] dims,int blankAt,boolean simple)throws Exception{
            PdfDocument pdf=new PdfDocument();Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            try{for(int i=0;i<dims.length;i++){
                int width=dims[i][0],height=dims[i][1];PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(width,height,i+1).create());Canvas canvas=page.getCanvas();canvas.drawColor(Color.WHITE);
                if(i!=blankAt&&!simple){
                    paint.setStyle(Paint.Style.FILL);paint.setColor(swatch(i));canvas.drawRect(width*.12f,height*.12f,width*.34f,height*.24f,paint);
                    paint.setColor(0xff26364c);canvas.drawRect(width*.75f,height*.13f,width*.86f,height*.25f,paint);
                    paint.setColor(Color.BLACK);paint.setStrokeWidth(Math.max(1,width*.004f));canvas.drawLine(width*.13f,height*.30f,width*.84f,height*.30f,paint);
                    paint.setTextSize(Math.max(8,Math.min(width,height)*.047f));paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));canvas.drawText("PDF QA "+(i+1),width*.12f,height*.90f,paint);
                }
                pdf.finishPage(page);
            }try(OutputStream out=output(f)){pdf.writeTo(out);}}finally{pdf.close();}
            check(f.file.isFile()&&f.file.length()>100,"native PdfDocument created real input PDF");
        }
        void write(Fixture f,byte[] content)throws Exception{try(OutputStream out=output(f)){out.write(content);}}
        void zeroPages(Fixture f)throws Exception{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();String[] objects={"<< /Type /Catalog /Pages 2 0 R >>","<< /Type /Pages /Kids [] /Count 0 >>"};int[] offsets=new int[objects.length];
            bytes.write("%PDF-1.4\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            for(int i=0;i<objects.length;i++){offsets[i]=bytes.size();bytes.write(((i+1)+" 0 obj\n"+objects[i]+"\nendobj\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));}
            int xref=bytes.size();bytes.write("xref\n0 3\n0000000000 65535 f \n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            for(int offset:offsets)bytes.write(String.format(Locale.ROOT,"%010d 00000 n \n",offset).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            bytes.write(("trailer\n<< /Size 3 /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));write(f,bytes.toByteArray());
        }
        Ink.Doc read(Fixture input,int[][] dims)throws Exception{
            check("application/pdf".equals(resolver.getType(input.uri)),"DocumentsProvider reports PDF MIME type");
            Ink.Doc doc;try(HeapWatch watch=new HeapWatch()){doc=store.importFile(input.uri,resolver.getType(input.uri),input.file.getName());documents.add(doc);watch.finish("native import "+dims.length+" pages",input.file.length());}
            check(doc.pages.size()==dims.length,"native import retains all pages");
            check(new File(store.root,doc.id+".json").isFile(),"native import persists document atomically");
            HashSet<String> names=new HashSet<>();
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(input.file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer reference=new PdfRenderer(fd)){
                check(reference.getPageCount()==dims.length,"source is valid native PDF with expected count");
                for(int i=0;i<dims.length;i++){
                    Ink.Page page=doc.pages.get(i);int width=dims[i][0],height=dims[i][1];float scale=Math.min(2.5f,2000f/Math.max(width,height));int desiredW=Math.max(1,(int)(width*scale)),desiredH=Math.max(1,(int)(height*scale));
                    check(!page.infinite&&page.pattern.equals("blank")&&page.strokes.isEmpty(),"imported page is fixed-size blank-paper background, without invented strokes");
                    check(names.add(page.background)&&store.asset(page.background).isFile(),"each PDF page has a distinct preserved image resource");
                    Bitmap imported=store.bitmap(page.background,2400),expected=null;
                    try{check(imported.getWidth()==desiredW&&imported.getHeight()==desiredH&&Math.max(desiredW,desiredH)<=2000,"import keeps established maximum raster dimensions/aspect");
                        try(PdfRenderer.Page source=reference.openPage(i)){expected=render(source,desiredW,desiredH);}
                        check(imported.sameAs(expected),"lossless PNG background exactly matches independent native source raster at the established import resolution, page "+(i+1));
                    }finally{imported.recycle();if(expected!=null)expected.recycle();}
                }
            }
            return doc;
        }
        Bitmap render(PdfRenderer.Page page,int width,int height){Bitmap b=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);try{b.eraseColor(Color.WHITE);page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return b;}catch(RuntimeException|Error e){b.recycle();throw e;}}
        Ink.Doc persisted(Ink.Doc doc)throws Exception{File file=new File(store.root,doc.id+".json");String text=new String(java.nio.file.Files.readAllBytes(file.toPath()),java.nio.charset.StandardCharsets.UTF_8);return Ink.Doc.parse(new org.json.JSONObject(text));}
        int sample(Bitmap b,float x,float y){return b.getPixel(Math.max(0,Math.min(b.getWidth()-1,Math.round(x*(b.getWidth()-1)))),Math.max(0,Math.min(b.getHeight()-1,Math.round(y*(b.getHeight()-1)))));}
        int delta(int a,int b){return Math.max(Math.abs(Color.red(a)-Color.red(b)),Math.max(Math.abs(Color.green(a)-Color.green(b)),Math.abs(Color.blue(a)-Color.blue(b))));}
        void closeColor(Bitmap bitmap,float x,float y,int wanted,int tolerance,String what){int actual=sample(bitmap,x,y);check(delta(actual,wanted)<=tolerance,what+" expected="+Integer.toHexString(wanted)+" actual="+Integer.toHexString(actual));}
        void compare(Bitmap actual,Bitmap expected,String label){int width=actual.getWidth(),height=actual.getHeight();check(width==expected.getWidth()&&height==expected.getHeight(),"visual comparison dimensions agree");int[] a=new int[width],b=new int[width];long bad=0,sum=0,total=(long)width*height;for(int y=0;y<height;y++){actual.getPixels(a,0,width,0,y,width,1);expected.getPixels(b,0,width,0,y,width,1);for(int x=0;x<width;x++){int d=delta(a[x],b[x]);sum+=d;if(d>20)bad++;}}
            double fraction=(double)bad/total,mean=(double)sum/total;report.append(label).append(" native PDF pixel comparison: >20 RGB channel delta ").append(String.format(Locale.ROOT,"%.3f%%, mean max-channel delta %.3f",100*fraction,mean)).append('\n');
            // Source vectors are rasterized by the existing import/export contract, not preserved verbatim.
            // Permit differences at antialiased vector edges while catching shifted/cropped/wrong pages.
            check(fraction<.03&&mean<6,"re-export visual fidelity within tolerance: "+label);
        }
        void reexport(Ink.Doc doc,Fixture out,String label)throws Exception{try(HeapWatch watch=new HeapWatch()){try(OutputStream stream=output(out)){store.exportPdf(doc,stream);}watch.finish(label,out.file.length());}check(out.file.isFile()&&out.file.length()>100,"PDF output is nonempty through document provider");}
        byte[] digest(File file)throws Exception{java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1)md.update(buffer,0,n);}return md.digest();}
        void verifyExport(Fixture original,Fixture exported,Ink.Doc doc,int[] expectedOrder,int blankAt,boolean allPixels)throws Exception{
            try(ParcelFileDescriptor inFd=ParcelFileDescriptor.open(original.file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer source=new PdfRenderer(inFd);ParcelFileDescriptor outFd=ParcelFileDescriptor.open(exported.file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer actual=new PdfRenderer(outFd)){
                check(actual.getPageCount()==expectedOrder.length,"native PDF export retains page count");
                for(int i=0;i<expectedOrder.length;i++){
                    int originalIndex=expectedOrder[i];Ink.Page stored=doc.pages.get(i);
                    try(PdfRenderer.Page outputPage=actual.openPage(i);PdfRenderer.Page sourcePage=source.openPage(originalIndex)){
                        int w=outputPage.getWidth(),h=outputPage.getHeight(),expectedH=Math.max(100,Math.round(stored.height*600/stored.width));
                        check(w==600&&Math.abs(h-expectedH)<=1,"fixed 600-point export width and proportional page height, page "+(i+1));
                        check(Math.abs((double)h/w-(double)stored.height/stored.width)<.005,"original page aspect retained after normalizing PDF dimensions");
                        Bitmap rendered=render(outputPage,w,h),reference=null;
                        try{closeColor(rendered,.23f,.18f,originalIndex==blankAt?Color.WHITE:swatch(originalIndex),6,"page order/identity swatch "+(i+1));closeColor(rendered,.50f,.40f,Color.WHITE,6,"white paper background");
                            if(allPixels||i==0||i==expectedOrder.length-1){reference=render(sourcePage,w,h);compare(rendered,reference,"page "+(i+1));}
                        }finally{rendered.recycle();if(reference!=null)reference.recycle();}
                    }
                }
            }
        }
        Ink.Layer layer(Ink.Page p,String id,boolean visible,boolean locked){Ink.Layer l=new Ink.Layer();l.id=id;l.name=id;l.visible=visible;l.locked=locked;p.layers.add(l);return l;}
        Ink.Stroke annotation(Ink.Page page,String layer,String tool,int color,float y,float width){Ink.Stroke s=new Ink.Stroke();s.layer=layer;s.tool=tool;s.color=color;s.width=width;for(int i=0;i<=30;i++)s.points.add(new Ink.Pt(page.width*(.30f+i*.40f/30),page.height*y,1,0,0));page.strokes.add(s);return s;}
        void annotations(Ink.Doc doc){Ink.Page p=doc.pages.get(0);layer(p,"top",true,false);layer(p,"hidden",false,false);layer(p,"locked",true,true);layer(p,"cut",true,false);
            annotation(p,"base","pen",Color.RED,.50f,38);Ink.Stroke top=annotation(p,"top","marker",Color.BLUE,.50f,100);top.cuts.add(new Ink.Cut(p.width*.43f,p.height*.50f,32));annotation(p,"hidden","pen",Color.GREEN,.60f,34);annotation(p,"locked","pen",Color.BLACK,.70f,34);Ink.Stroke lower=annotation(p,"cut","pen",Color.MAGENTA,.78f,40);lower.cuts.add(new Ink.Cut(p.width*.50f,p.height*.78f,35));p.order();}
        void verifyAnnotations(Fixture out,boolean markerVisible)throws Exception{
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(out.file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer reader=new PdfRenderer(fd);PdfRenderer.Page page=reader.openPage(0)){
                Bitmap b=render(page,page.getWidth(),page.getHeight());try{
                    int overlap=sample(b,.57f,.50f);if(markerVisible)check(Color.red(overlap)>165&&Color.red(overlap)<210&&Color.blue(overlap)>48&&Color.blue(overlap)<100&&Color.green(overlap)<25,"translucent top marker composes exactly once over visible red ink: "+Integer.toHexString(overlap));else closeColor(b,.57f,.50f,Color.RED,15,"changing visibility invalidates PDF cache and reveals red");
                    closeColor(b,.43f,.50f,Color.RED,15,"marker eraser hole reveals underlying red without erasing lower layer");closeColor(b,.50f,.60f,Color.WHITE,15,"hidden green layer not exported");closeColor(b,.50f,.70f,Color.BLACK,15,"locked-but-visible ink exported");closeColor(b,.50f,.78f,Color.WHITE,15,"vector eraser hole preserved on imported background");closeColor(b,.65f,.78f,Color.MAGENTA,15,"un-erased magenta retained");closeColor(b,.23f,.18f,swatch(0),6,"annotations retain original PDF background");
                }finally{b.recycle();}
            }
        }
        Set<String> names(File path){String[] entries=path.list();return entries==null?new HashSet<>():new HashSet<>(Arrays.asList(entries));}
        Set<String> pdfTemps(){Set<String> all=names(context.getCacheDir());all.removeIf(name->!(name.endsWith(".pdf.tmp")||name.matches("[0-9a-fA-F-]{36}\\.pdf")));return all;}
        void failedImport(Fixture source,String label,boolean requireLimit)throws Exception{
            Set<String> assetsBefore=names(store.assets),docsBefore=names(store.root),tempBefore=pdfTemps();Exception failure=null;
            try{Ink.Doc unexpected=store.importFile(source.uri,"application/pdf",source.file.getName());documents.add(unexpected);}catch(Exception expected){failure=expected;}
            check(failure!=null,"invalid/unsupported PDF rejected: "+label);if(requireLimit)check(failure.getMessage()!=null&&failure.getMessage().contains("500"),"501-page rejection is explicit");
            check(assetsBefore.equals(names(store.assets))&&docsBefore.equals(names(store.root))&&tempBefore.equals(pdfTemps()),"failed import leaves no new assets, notebook or temporary PDF: "+label);
            report.append("Rejected ").append(label).append(" ( ").append(failure.getClass().getSimpleName()).append(" )\n");
        }
        void failedOutput(Ink.Doc doc)throws Exception{
            // Fresh key cannot reuse a successfully cached file; fail after output begins.
            Ink.Doc unique=doc.copy();unique.pages.get(0).paper=0xfffdfdfd;Set<String> before=pdfTemps();final int[] written={0};boolean failed=false;
            OutputStream failure=new OutputStream(){@Override public void write(int n)throws IOException{if(written[0]>=256)throw new IOException("synthetic PDF destination failure");written[0]++;}@Override public void write(byte[] b,int off,int len)throws IOException{int take=Math.max(0,Math.min(len,256-written[0]));written[0]+=take;if(take<len)throw new IOException("synthetic PDF destination failure");}};
            try{store.exportPdf(unique,failure);}catch(IOException expected){failed=true;}
            check(failed&&written[0]==256,"native export propagates partial destination failure");check(before.equals(pdfTemps()),"failed PDF output removes incomplete cache file");
            Fixture retry=fixture("retry-export");reexport(unique,retry,"valid retry after partial output failure");try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(retry.file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer pdf=new PdfRenderer(fd)){check(pdf.getPageCount()==unique.pages.size(),"retry exports all pages after output failure");}
        }
        int[] order(int count){int[] result=new int[count];for(int i=0;i<count;i++)result[i]=i;return result;}
        void progress(String label){Bundle status=new Bundle();status.putString("stream","PDF QA: "+label+"\n");sendStatus(0,status);}
        String run()throws Exception{
            Set<String> initialCache=names(context.getCacheDir());
            try{
                progress("ordinary genuine PDF import");Fixture source=fixture("source");make(source,ordinary,4,false);Ink.Doc doc=read(source,ordinary);
                Ink.Doc reload=persisted(doc);for(int i=0;i<ordinary.length;i++)check(Math.abs(reload.pages.get(i).width-doc.pages.get(i).width)<.01f&&Math.abs(reload.pages.get(i).height-doc.pages.get(i).height)<.01f&&reload.pages.get(i).background.equals(doc.pages.get(i).background),"page dimensions and resource link survive actual persistence");
                progress("first real PDF export + cached repeat");Fixture first=fixture("first-export"),repeat=fixture("repeat-export");reexport(doc,first,"cold PDF 5 pages");verifyExport(source,first,doc,order(ordinary.length),4,true);reexport(reload,repeat,"cached PDF 5 pages after independent parse");check(Arrays.equals(digest(first.file),digest(repeat.file)),"reopened identical PDF document exports byte-identical cached result");
                progress("annotated PDF, layered ink and cache invalidation");annotations(doc);store.write(doc);Ink.Doc edited=persisted(doc);Fixture annotated=fixture("annotated"),hidden=fixture("marker-hidden");reexport(edited,annotated,"5 pages with ordered layered annotations");verifyAnnotations(annotated,true);edited.pages.get(0).layer("top").visible=false;reexport(edited,hidden,"5 pages after visibility change");verifyAnnotations(hidden,false);check(!Arrays.equals(digest(annotated.file),digest(hidden.file)),"edited visible content invalidates PDF file cache");
                Collections.swap(reload.pages,0,1);Fixture reordered=fixture("reordered");reexport(reload,reordered,"5 pages reordered");int[] reversed=order(ordinary.length);reversed[0]=1;reversed[1]=0;verifyExport(source,reordered,reload,reversed,4,true);
                progress("bad PDF inputs and interrupted destination");Fixture empty=fixture("empty"),broken=fixture("malformed"),truncated=fixture("truncated"),zero=fixture("zero-pages"),many=fixture("501-pages"),missing=fixture("missing");
                write(empty,new byte[0]);write(broken,"%PDF-1.7\nthis is not a PDF xref or page tree".getBytes(java.nio.charset.StandardCharsets.US_ASCII));try(InputStream in=new FileInputStream(source.file)){byte[] head=new byte[80];int n=in.read(head);write(truncated,Arrays.copyOf(head,n));}zeroPages(zero);int[][] pages501=new int[501][2];for(int[] p:pages501){p[0]=64;p[1]=64;}make(many,pages501,-1,true);android.provider.DocumentsContract.deleteDocument(resolver,missing.uri);ownedUris.remove(missing.uri);
                failedImport(empty,"empty input",false);failedImport(broken,"malformed PDF",false);failedImport(truncated,"truncated genuine PDF",false);failedImport(zero,"zero-page PDF",false);failedImport(many,"501-page PDF",true);failedImport(missing,"missing provider content",false);failedOutput(doc);
                progress("large 12-page PDF");int[][] big=new int[12][2];for(int i=0;i<big.length;i++){big[i]=i%2==0?new int[]{850,1100}:new int[]{1200,850};}Fixture bigInput=fixture("large-source"),bigOutput=fixture("large-export");make(bigInput,big,-1,false);Ink.Doc large=read(bigInput,big);reexport(large,bigOutput,"cold PDF 12 pages");verifyExport(bigInput,bigOutput,large,order(big.length),-1,false);
                progress("extreme aspect ratio persistence probes");int[][] extreme={{100,1200},{1200,100}};Fixture extremeInput=fixture("extreme-aspects");make(extremeInput,extreme,-1,false);Ink.Doc extremeDoc=read(extremeInput,extreme),extremeReload=persisted(extremeDoc);
                boolean exact=true;for(int i=0;i<extreme.length;i++){Ink.Page before=extremeDoc.pages.get(i),after=extremeReload.pages.get(i);double ratio=(double)before.height/before.width,reloaded=(double)after.height/after.width;report.append("Extreme aspect page ").append(i+1).append(": imported ").append(before.width).append('x').append(before.height).append(" reloaded ").append(after.width).append('x').append(after.height).append(" aspect ").append(ratio).append(" -> ").append(reloaded).append('\n');exact&=Math.abs(ratio-reloaded)<.005;}
                check(exact,"Extreme PDF proportions preserved after actual save/reload; native report before failure:\n"+report);
                return report.toString();
            }finally{
                for(Ink.Doc doc:documents){for(Ink.Page page:doc.pages)if(!page.background.isEmpty())try{store.asset(page.background).delete();}catch(IOException ignored){}store.delete(doc);}
                for(Uri uri:ownedUris)try{android.provider.DocumentsContract.deleteDocument(resolver,uri);}catch(Exception ignored){}
                for(String name:names(context.getCacheDir()))if(!initialCache.contains(name)&&name.startsWith("folio-pdf-")&&name.endsWith(".pdf"))new File(context.getCacheDir(),name).delete();
            }
        }
    }
    File writableQaDirectory(File parent)throws IOException{
        if(parent==null)throw new IOException("storage directory unavailable");File directory=new File(parent,"qa");
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("cannot create QA directory");
        // canWrite alone is unreliable on emulated/scoped storage. Actually verify the test sink.
        File probe=File.createTempFile("write-probe-",".tmp",directory);
        try{try(OutputStream out=new FileOutputStream(probe)){out.write(37);out.flush();}try(InputStream in=new FileInputStream(probe)){if(in.read()!=37||in.read()!=-1)throw new IOException("QA write verification failed");}}
        finally{if(!probe.delete()&&probe.exists())throw new IOException("cannot clean QA write probe");}
        return directory;
    }
    File selectQaDirectory(Context context)throws IOException{
        String externalFailure;
        try{File directory=writableQaDirectory(context.getExternalFilesDir(null));Bundle status=new Bundle();status.putString("stream","QA storage: verified app-specific external files\n");sendStatus(0,status);return directory;}
        catch(IOException|RuntimeException unavailable){externalFailure=unavailable.getClass().getSimpleName()+": "+unavailable.getMessage();}
        try{File directory=writableQaDirectory(context.getCacheDir());Bundle status=new Bundle();status.putString("stream","QA storage: verified app-private cache fallback (external: "+externalFailure+")\n");sendStatus(0,status);return directory;}
        catch(IOException|RuntimeException unavailable){throw new IOException("No writable QA output directory; external: "+externalFailure+"; private cache: "+unavailable.getClass().getSimpleName()+": "+unavailable.getMessage(),unavailable);}
    }
    void main(Runnable work)throws Exception{final Throwable[] error={null};runOnMainSync(()->{try{work.run();}catch(Throwable t){error[0]=t;}});if(error[0]!=null)throw new RuntimeException(error[0]);}
    @Override public void onCreate(Bundle args){super.onCreate(args);String mode=args==null?"false":args.getString("export_perf","false");exportBaseline="baseline".equals(mode);exportOnly=exportBaseline||"true".equals(mode);saveOomOnly=args!=null&&"true".equals(args.getString("save_oom","false"));pdfRoundtripOnly=args!=null&&"true".equals(args.getString("pdf_roundtrip","false"));start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        store=new NotebookStore(getTargetContext());qa=selectQaDirectory(getTargetContext());ToolTextures.init(getTargetContext().getAssets());StrokeTextures.init(getTargetContext().getAssets());
        if(exportBaseline&&saveOomOnly)throw new IllegalArgumentException("save_oom is candidate-only; do not combine it with export_perf baseline");
        if(pdfRoundtripOnly){String report=new PdfRoundTrip().run();result.putString("stream","PASS "+assertions+" genuine Android PDF import/export checks\n"+report);finish(Activity.RESULT_OK,result);return;}
        if(saveOomOnly){saveOomRegression();result.putString("stream","PASS "+assertions+" native transient save OOM checks\n");finish(Activity.RESULT_OK,result);return;}
        if(exportOnly){exportCacheRegression();String report=exportStress();result.putString("stream","PASS "+assertions+" isolated native export checks\n"+cacheObservation+report);finish(Activity.RESULT_OK,result);return;}
        check(ToolTextures.sprites.size()==9&&ToolTextures.flats.size()==3,"nine physical sprites plus compass/ruler/tape");check(StrokeTextures.sources.size()==6,"six original ink material resources decoded");
        Bitmap area=Bitmap.createBitmap(160,230,Bitmap.Config.ARGB_8888),whole=area.copy(Bitmap.Config.ARGB_8888,true);ToolArt.draw(new Canvas(area),"eraser",80,10,2.5f,Color.RED,"area");ToolArt.draw(new Canvas(whole),"eraser",80,10,2.5f,Color.RED,"stroke");check(!area.sameAs(whole),"area and action erasers have different real body textures");area.recycle();whole.recycle();
        Bitmap atlas=Bitmap.createBitmap(1600,1120,Bitmap.Config.ARGB_8888);Canvas output=new Canvas(atlas);output.drawColor(Studio.SURFACE);Paint label=new Paint(3);label.setTypeface(Typeface.create("sans-serif-medium",0));label.setColor(Studio.TEXT);label.setTextSize(26);output.drawText("Folio 1.11 - original materials / unified graphite tools",28,40,label);
        String[] tools={"pen","fountain","brush","pencil","marker","eraser","eraser","laser","compass"};for(int i=0;i<tools.length;i++){int x=80+i*177;if(i<8)ToolArt.draw(output,tools[i],x,75,2.3f,0xffb5b3ff,i==6?"stroke":"area");else ToolTextures.flat(output,"compass",x,170,140,Studio.ACCENT);label.setTextSize(16);output.drawText(i==5?"area":i==6?"stroke":tools[i],x-25,298,label);}
        label.setColor(0xffeae9e3);output.drawRoundRect(18,320,1582,1100,24,24,label);Ink.Stroke pencil=line("pencil",0xff2e415a,70,110,1800);Bitmap committed=render(pencil,false),live=render(pencil,true);int min=255,max=0,different=0;for(int y=95;y<125;y++)for(int x=80;x<820;x++){int alpha=Color.alpha(committed.getPixel(x,y));min=Math.min(min,alpha);max=Math.max(max,alpha);if(Math.abs(alpha-Color.alpha(live.getPixel(x,y)))>2)different++;}
        check(max-min>35,"pencil has source grain inside its footprint");check(different<400,"live and committed pencil agree away from outline/chunk edges");output.drawBitmap(committed,30,270,null);label.setTextSize(20);label.setColor(Studio.TEXT);label.setColor(0xff34405b);output.drawText("Pencil grain - live, committed, retained raster and export",30,350,label);
        pencil.cuts.add(new Ink.Cut(430,110,28));Bitmap cut=render(pencil,false);check(Color.alpha(cut.getPixel(430,110))==0&&Color.alpha(cut.getPixel(390,110))>0,"area erase clips textured pencil only inside circle");cut.recycle();pencil.cuts.clear();
        int decoded=StrokeTextures.decodes,composed=StrokeTextures.compositions;for(int i=0;i<250;i++)StrokeTextures.apply(new Paint(),pencil);check(decoded==StrokeTextures.decodes&&composed==StrokeTextures.compositions,"repeated frames reuse decoded materials and shaders");
        for(String name:new String[]{"pen","fountain","brush","pencil","marker","rainbow","tape","line","rect","ellipse"}){Ink.Stroke sample=line(name,0xff3e485a,26,130,120);if(name.equals("tape"))sample.texture=3;Bitmap direct=render(sample,false),prepared=render(sample,true);int differences=0;for(int y=0;y<220;y+=2)for(int x=0;x<920;x+=2){int a=direct.getPixel(x,y),b=prepared.getPixel(x,y);if(Math.abs(Color.alpha(a)-Color.alpha(b))>6||Math.abs(Color.red(a)-Color.red(b))>6||Math.abs(Color.green(a)-Color.green(b))>6||Math.abs(Color.blue(a)-Color.blue(b))>6)differences++;}check(differences<150,"reusable export path matches ordinary renderer for "+name+" ("+differences+")");direct.recycle();prepared.recycle();}
        for(int id=0;id<=5;id++){Ink.Stroke tape=line("tape",0xff997bc5,65,110,250);tape.texture=id;Bitmap b=render(tape,false);output.save();output.translate(28+(id%2)*790,410+(id/2)*210);output.scale(.82f,.82f);output.drawBitmap(b,0,0,null);output.restore();label.setTextSize(18);label.setColor(0xff34405b);output.drawText(StrokeTextures.LABELS[id],35+(id%2)*790,420+(id/2)*210,label);int first=b.getPixel(100,110),varied=0;for(int x=110;x<800;x++)if(Math.abs(Color.red(b.getPixel(x,110))-Color.red(first))+Math.abs(Color.green(b.getPixel(x,110))-Color.green(first))+Math.abs(Color.blue(b.getPixel(x,110))-Color.blue(first))>5)varied++;if(id>0)check(varied>20,"tape pattern renders: "+id);else check(varied==0,"legacy plain tape remains plain, varied="+varied+" first="+Integer.toHexString(first)+" mid="+Integer.toHexString(b.getPixel(400,110)));b.recycle();}
        save(atlas,"materials-and-tools.png");atlas.recycle();committed.recycle();live.recycle();
        final Ink.Stroke longStroke=line("pencil",Color.BLACK,30,110,2400);final NotesView[] detached={null};main(()->{NotesView v=new NotesView(getTargetContext(),store);v.layout(0,0,920,220);v.open(new Ink.Doc());v.tx=v.ty=0;v.fit=v.zoom=1;detached[0]=v;Bitmap b=Bitmap.createBitmap(920,220,Bitmap.Config.ARGB_8888);check(v.longInk.draw(new Canvas(b),v,longStroke),"retained long pencil path activates");Bitmap direct=render(longStroke,false);int count=0;for(int y=105;y<115;y++)for(int x=100;x<800;x++)if(Math.abs(Color.alpha(b.getPixel(x,y))-Color.alpha(direct.getPixel(x,y)))>3)count++;check(count<150,"retained pencil grain agrees with ordinary renderer");b.recycle();direct.recycle();v.longInk.release();});
        Ink.Doc doc=new Ink.Doc();Ink.Page page=doc.page();page.infinite=false;page.pattern="blank";page.width=920;page.height=400;Ink.Layer top=new Ink.Layer();top.id="top";top.name="Чернила";page.layers.add(top);page.activeLayer="top";page.bookmark="Важная мысль";page.layers.get(0).locked=true;
        Ink.Stroke lower=line("pen",Color.RED,60,110,50),upper=line("pen",Color.BLUE,60,110,50);upper.layer="top";page.strokes.add(lower);page.strokes.add(upper);page.order();
        main(()->{NotesView v=detached[0];v.open(doc);v.eraserWidth=50;v.erase(400,110);check(lower.cuts.isEmpty()&&!page.strokes.get(1).cuts.isEmpty(),"locked layer survives circular eraser");Bitmap b=Bitmap.createBitmap(920,400,Bitmap.Config.ARGB_8888);InkRenderer.page(new Canvas(b),page,null,Collections.emptySet());check(Color.red(b.getPixel(400,110))>220&&Color.blue(b.getPixel(400,110))<80,"protected lower ink is redrawn inside erased top layer");top.visible=false;v.layersChanged();check(!page.visible(upper)&&!page.editable(upper),"hidden layer is neither visible nor editable");b.eraseColor(0);InkRenderer.page(new Canvas(b),page,null,Collections.emptySet());check(Color.red(b.getPixel(200,110))>220&&Color.blue(b.getPixel(200,110))<80,"hidden top layer excluded from page renderer");b.recycle();});
        main(()->{NotesView v=detached[0];Ink.Doc layered=new Ink.Doc();layered.page().infinite=false;layered.page().pattern="blank";layered.page().width=920;layered.page().height=400;Ink.Layer foreground=new Ink.Layer();foreground.id="foreground";layered.page().layers.add(foreground);Ink.Stroke marker=line("marker",Color.BLUE,80,110,250);marker.layer=foreground.id;layered.page().strokes.add(marker);v.open(layered);v.tx=v.ty=0;v.fit=v.zoom=1;v.draft=line("pen",Color.RED,60,110,250);v.prepareDraftLayers();Bitmap frame=Bitmap.createBitmap(920,220,Bitmap.Config.ARGB_8888);v.draw(new Canvas(frame));int pixel=frame.getPixel(400,110);check(Color.blue(pixel)>=65&&Color.blue(pixel)<=74&&Color.red(pixel)>170,"live lower-layer draft stays beneath translucent foreground without double opacity");v.draft=null;v.draftUpper.clear();Ink.Stroke moved=line("pen",Color.RED,60,110,250);layered.page().strokes.add(0,moved);v.indexAll();v.rebuild();v.selection.add(moved);v.moving=true;v.moveDx=20;v.prepareMoveLayers();v.draw(new Canvas(frame));check(Color.blue(frame.getPixel(400,110))>=65&&Color.blue(frame.getPixel(400,110))<=74,"moving lower-layer lasso selection retains foreground opacity");v.moving=false;v.moveStack.clear();v.selection.clear();frame.recycle();});
        infiniteLassoBands(detached[0]);
        File temporarySound=store.asset(Ink.id()+".m4a");Ink.Audio audio=new Ink.Audio();audio.file=temporarySound.getName();audio.page=page.id;audio.duration=12345;audio.name="Проверка аудио";doc.audio.add(audio);byte[] payload={0,0,0,20,102,116,121,112};try(OutputStream out=new FileOutputStream(temporarySound)){out.write(payload);}Ink.Doc imported=null;File archive=new File(qa,"roundtrip.folio");try{try(OutputStream out=new FileOutputStream(archive)){store.exportArchive(doc,out);}try(ZipFile zip=new ZipFile(archive)){check(zip.getEntry("assets/"+audio.file)!=null,"audio payload is embedded in editable archive");}imported=store.importFile(Uri.fromFile(archive),"application/zip","test.folio");check(imported.audio.size()==1&&Arrays.equals(java.nio.file.Files.readAllBytes(store.asset(imported.audio.get(0).file).toPath()),payload),"audio archive import preserves exact payload under new safe name");check(imported.page().bookmark.equals(page.bookmark)&&imported.page().layers.size()==2&&imported.page().layers.get(0).locked,"bookmarks and layer metadata survive actual archive export/import");check(imported.audio.get(0).page.equals(imported.page().id),"audio links retain stable page identifiers");}finally{temporarySound.delete();if(imported!=null){for(Ink.Audio r:imported.audio)store.asset(r.file).delete();store.delete(imported);}archive.delete();}
        File png=new File(qa,"hidden-layer.png"),pdf=new File(qa,"hidden-layer.pdf");try(OutputStream out=new FileOutputStream(png)){store.exportPng(page,out);}Bitmap exported=BitmapFactory.decodeFile(png.toString());check(Color.red(exported.getPixel(300,165))>220&&Color.blue(exported.getPixel(300,165))<80,"PNG export honors hidden and locked layers");exported.recycle();try(OutputStream out=new FileOutputStream(pdf)){store.exportPdf(doc,out);}try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);android.graphics.pdf.PdfRenderer reader=new android.graphics.pdf.PdfRenderer(fd)){check(reader.getPageCount()==1,"layer-aware PDF export is valid");}
        exportCacheRegression();
        check(AgentTextCheck.exact("Увеличивается.","увеличивается"),"text check ignores case and punctuation");check(!AgentTextCheck.exact("увеличивается","увюличивается"),"text check catches a written е that looks like ю");check(AgentTextCheck.readable("Сегодня хорошая погода","Сегодня хорошая погода",99),"matching OCR text is marked readable at high confidence");check(!AgentTextCheck.readable("Сегодня хорошая погода","Сегодня хорошая погода",20),"low OCR confidence requires visual review");check(AgentTextCheck.sizeMatches(20.9f,22f)&&!AgentTextCheck.sizeMatches(48f,22f),"word-size check accepts normalized height and rejects an oversized word");
        Bitmap text=Bitmap.createBitmap(1500,350,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(text);c.drawColor(Color.WHITE);Paint font=new Paint(3);font.setColor(Color.BLACK);font.setTextSize(76);font.setTypeface(Typeface.create("sans-serif",0));c.drawText("Folio notes 2026",45,120,font);c.drawText("Привет мир 2026",45,250,font);String recognized=OcrStudio.recognize(getTargetContext(),text);check(recognized.toLowerCase(Locale.ROOT).contains("folio"),"bundled native OCR recognizes English");check(recognized.toLowerCase(Locale.ROOT).contains("привет"),"bundled native OCR recognizes Russian offline");save(text,"ocr-test.png");text.recycle();
        Intent intent=new Intent(getTargetContext(),MainActivity.class);intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);activity=(MainActivity)startActivitySync(intent);for(int i=0;i<100&&!activity.ready;i++)SystemClock.sleep(50);check(activity.ready,"updated ordinary activity loads existing library");
        SystemClock.sleep(1200);originalDoc=activity.current;main(()->{if(activity.canvas==null){temporaryUi=true;activity.current=new Ink.Doc();activity.buildEditor();}});SystemClock.sleep(350);if(activity.canvas!=null){final Studio.Sheet[] sheet={null};main(()->sheet[0]=FeatureStudio.show(activity));SystemClock.sleep(550);Bitmap screenshot=getUiAutomation().takeScreenshot();if(screenshot!=null){save(screenshot,"workshop.png");screenshot.recycle();}main(()->{check(sheet[0].isShowing()&&sheet[0].card.getAlpha()>.99f,"unified workshop card opens and animates without crash");sheet[0].dismissNow();sheet[0]=CompactInspector.compass(activity);});SystemClock.sleep(550);main(()->{check(sheet[0].isShowing(),"compact compass settings open without crash");sheet[0].dismissNow();});}
        final Studio.Sheet[] panel={null};for(int option=0;option<5;option++){final int o=option;main(()->{panel[0]=o==0?LayerStudio.show(activity):o==1?NotebookNavigator.show(activity):o==2?activity.audio.show():o==3?activity.ocr.show():activity.backup.show();});SystemClock.sleep(300);main(()->{check(panel[0]!=null&&panel[0].isShowing(),"native content settings open without crash: "+o);panel[0].dismissNow();});}
        Uri tree=android.provider.DocumentsContract.buildTreeDocumentUri(BackupTestProvider.AUTHORITY,"root");File providerDir=new File(getTargetContext().getCacheDir(),"backup-provider-qa");HashSet<String> before=new HashSet<>();File[] old=providerDir.listFiles();if(old!=null)for(File f:old)before.add(f.getName());BackupStudio backup=new BackupStudio(activity);try{Ink.Doc safe=new Ink.Doc();safe.title="Native backup";safe.page().bookmark="Copied";backup.write(safe,tree);File[] files=providerDir.listFiles();int copied=0;if(files!=null)for(File f:files)if(!before.contains(f.getName())){try(ZipFile z=new ZipFile(f)){check(z.getEntry("document.json")!=null,"DocumentsContract backup contains real editable document");}copied++;f.delete();}check(copied==1,"versioned backup uses selected DocumentsProvider folder");}finally{backup.worker.shutdown();}
        result.putString("stream","PASS "+assertions+" native 1.11 enhancement checks. Original materials, eraser variants, live/committed/retained grain, protected/hidden layers, real .folio audio roundtrip, PNG/PDF, English/Russian OCR and animated cards. Microphone capture and an external cloud account were not used.\n");finish(Activity.RESULT_OK,result);
    }catch(Throwable t){StringWriter trace=new StringWriter();t.printStackTrace(new PrintWriter(trace));result.putString("stream","FAIL after "+assertions+" checks\n"+trace);finish(Activity.RESULT_CANCELED,result);}finally{if(temporaryUi&&activity!=null)try{main(()->{activity.current=originalDoc;activity.canvas=null;if(originalDoc==null)activity.library();else activity.buildEditor();});}catch(Exception ignored){}if(store!=null)store.io.shutdown();}}
}
