package ru.folio.notes;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.zip.*;
import javax.imageio.ImageIO;

/** Runs production stream, cache-key and query helpers on deterministic non-user fixtures. */
public final class FolioExportPerfTests {
    static int checks;
    static volatile long blackhole;
    static void check(boolean value,String what){if(!value)throw new AssertionError(what);checks++;}
    static Ink.Doc doc(int count){
        Ink.Doc doc=new Ink.Doc();doc.title="⌘ Тетрадь \"А\" \\ ☃\n\t /";doc.folder="/Данные";doc.pages.clear();
        for(int p=0;p<5;p++){
            Ink.Page page=new Ink.Page();page.bookmark=p%2==0?"Глава \" "+p:"";page.layers.clear();
            for(int i=0;i<64;i++){Ink.Layer l=new Ink.Layer();l.id="layer-"+i;l.name="слой "+i;l.visible=i%7!=0;l.locked=i%11==0;page.layers.add(l);}
            page.activeLayer="layer-1";doc.pages.add(page);
            for(int j=p;j<count;j+=5){
                Ink.Stroke s=new Ink.Stroke();s.layer="layer-"+(j%64);s.action="action-"+(j/3);s.tool=j%13==0?"marker":j%17==0?"brush":j%19==0?"tape":j%37==0?"text":"pen";s.text=s.tool.equals("text")?"Текст / αβ Σ\n"+j:"";s.width=2+j%18;s.color=0x9f4f3d71+j;s.revealed=j%2==0;s.texture=j%6;
                for(int n=0;n<12;n++)s.points.add(new Ink.Pt((j%200)*5.1f+n*.4f,(j%150)*7.2f+n*.9f,.2f+n*.07f,.03f*n,n/10f,n/6f));
                if(j%11==0){s.cuts.add(new Ink.Cut(4,5,7,10,12));s.cuts.add(new Ink.Cut(8,9,10,11,13));s.cuts.add(new Ink.Cut(3,5,6,12,16));}
                page.strokes.add(s);
            }
        }
        return doc;
    }
    static final class Sink extends OutputStream {
        long length,writes;
        public void write(int v){length++;writes++;}
        public void write(byte[] b,int off,int len){length+=len;writes++;}
    }
    // These are the exact pre-change NotebookStore save and archive paths.
    static void legacyWrite(Ink.Doc doc,OutputStream output)throws IOException{
        OutputStreamWriter writer=new OutputStreamWriter(output,StandardCharsets.UTF_8);InkJsonWriter.write(doc,writer);writer.flush();
    }
    static void legacyArchive(Ink.Doc doc,OutputStream output,FolioStreams.Assets assets)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(output)){zip.setLevel(Deflater.BEST_SPEED);
            zip.putNextEntry(new ZipEntry("document.json"));OutputStreamWriter writer=new OutputStreamWriter(zip,StandardCharsets.UTF_8);InkJsonWriter.write(doc,writer);writer.flush();zip.closeEntry();
            HashSet<String> names=new HashSet<>();for(Ink.Page p:doc.pages)if(!p.background.isEmpty())names.add(p.background);
            for(Ink.Audio audio:doc.audio)names.add(audio.file);for(String name:names){zip.putNextEntry(new ZipEntry("assets/"+name));try(InputStream in=new FileInputStream(assets.resolve(name))){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)zip.write(b,0,n);}zip.closeEntry();}
        }
    }
    static byte[] legacyRead(InputStream in,long max)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("oversize");out.write(b,0,n);}return out.toByteArray();}
    static void zipCompare(File baseline,File candidate)throws Exception{
        try(ZipFile a=new ZipFile(baseline);ZipFile b=new ZipFile(candidate)){
            check(a.size()==b.size(),"same archive entry count");Enumeration<? extends ZipEntry> entries=a.entries();
            while(entries.hasMoreElements()){
                ZipEntry entry=entries.nextElement(),other=b.getEntry(entry.getName());check(other!=null&&entry.getSize()==other.getSize()&&entry.getCrc()==other.getCrc(),"same asset size/CRC "+entry.getName());
                try(InputStream ra=a.getInputStream(entry);InputStream rb=b.getInputStream(other)){byte[] one=new byte[65536],two=new byte[65536];int nr;while((nr=ra.read(one))!=-1){int m=0,k;while(m<nr&&(k=rb.read(two,m,nr-m))!=-1)m+=k;check(m==nr,"same chunk length");for(int i=0;i<nr;i++)if(one[i]!=two[i])throw new AssertionError("archive payload changed "+entry.getName());}check(rb.read()==-1,"same EOF");}
            }
        }
    }
    static void transferTests()throws Exception{
        byte[] fixture=new byte[257683];new Random(17).nextBytes(fixture);byte[] buffer=new byte[1024];ByteArrayOutputStream output=new ByteArrayOutputStream();
        check(FolioStreams.copyBounded(new ByteArrayInputStream(fixture),output,fixture.length,buffer)==fixture.length&&Arrays.equals(fixture,output.toByteArray()),"exact-limit copy");
        output.reset();boolean rejected=false;try{FolioStreams.copyBounded(new ByteArrayInputStream(fixture),output,fixture.length-1,buffer);}catch(IOException expected){rejected=true;}
        check(rejected&&output.size()<=fixture.length-1,"limit checked before writing offending chunk");
        check(Arrays.equals(fixture,FolioStreams.readBounded(new ByteArrayInputStream(fixture),fixture.length)),"bounded read byte equality");
        check(FolioStreams.copyBounded(new ByteArrayInputStream(new byte[0]),output,0,buffer)==0,"empty transfer limit zero");
        final byte[] input={1,2,3};final ByteArrayInputStream inner=new ByteArrayInputStream(input);
        InputStream zeroRead=new FilterInputStream(inner){boolean first=true;@Override public int read(byte[] b,int p,int n)throws IOException{if(first){first=false;return 0;}return super.read(b,p,n);}};
        output.reset();check(FolioStreams.copyBounded(zeroRead,output,3,buffer)==3&&Arrays.equals(input,output.toByteArray()),"custom provider zero read no hang");
        rejected=false;try{FolioStreams.copyBounded(null,output,3,buffer);}catch(IOException expected){rejected=true;}check(rejected,"null provider input rejected");
        rejected=false;try{FolioStreams.copyBounded(new ByteArrayInputStream(fixture),new OutputStream(){public void write(int n)throws IOException{throw new IOException("injected failure");}},fixture.length,buffer);}catch(IOException expected){rejected=true;}check(rejected,"output failure propagated");
    }
    static Ink.Page independent(Ink.Page page){Ink.Page copy=page.copy();copy.strokes.clear();for(Ink.Stroke s:page.strokes){Ink.Stroke t=s.copy();t.points.clear();for(Ink.Pt p:s.points)t.points.add(new Ink.Pt(p.x,p.y,p.p,p.tilt,p.angle,p.azimuth));t.cuts.clear();for(Ink.Cut c:s.cuts)t.cuts.add(new Ink.Cut(c.x,c.y,c.r,c.z,c.w));copy.strokes.add(t);}return copy;}
    static String key(Ink.Page page,FolioStreams.Assets assets)throws Exception{return new PdfExportFingerprint(assets).page(page);}
    static void fingerprintTests(File root,FolioStreams.Assets assets)throws Exception{
        Ink.Page p=doc(100).pages.get(0);String base=key(p,assets);Ink.Page copy=independent(p);
        check(key(copy,assets).equals(base),"same PDF page across independent object identities");
        Ink.Stroke original=copy.strokes.get(0);Ink.Pt point=original.points.get(1);original.points.set(1,new Ink.Pt(point.x+1,point.y,point.p,point.tilt,point.angle,point.azimuth));check(!key(copy,assets).equals(base),"middle point mutation invalidates cache");
        copy=independent(p);Ink.Cut cut=copy.strokes.get(0).cuts.get(1);copy.strokes.get(0).cuts.set(1,new Ink.Cut(cut.x,cut.y,cut.r,cut.z+1,cut.w));check(!key(copy,assets).equals(base),"middle eraser-sweep endpoint invalidates cache");
        copy=independent(p);copy.layers.get(1).visible=!copy.layers.get(1).visible;check(!key(copy,assets).equals(base),"visibility invalidates cache");
        copy=independent(p);Collections.swap(copy.strokes,0,1);check(!key(copy,assets).equals(base),"ordered overlays invalidate cache");
        copy=independent(p);copy.strokes.get(0).revealed=!copy.strokes.get(0).revealed;check(!key(copy,assets).equals(base),"reveal flag invalidates cache");
        copy=independent(p);copy.bookmark="not visual";copy.viewX+=20;check(key(copy,assets).equals(base),"non-render state does not invalidate cache");
        copy=independent(p);copy.background="sample.png";File image=assets.resolve(copy.background);try(OutputStream out=new FileOutputStream(image)){out.write(new byte[]{1,2,3});}long date=image.lastModified();String bg=key(copy,assets);try(OutputStream out=new FileOutputStream(image)){out.write(new byte[]{3,2,1});}image.setLastModified(date);check(!key(copy,assets).equals(bg),"same-size same-mtime background bytes invalidate cache");image.delete();
        check(!PdfExportFingerprint.document(new String[]{base,"b"}).equals(PdfExportFingerprint.document(new String[]{"b",base})),"PDF page order is significant");
    }
    static void queryTests(Ink.Doc doc){
        for(Ink.Page page:doc.pages){Map<String,Integer> counts=NotebookQueries.layerCounts(page);
            for(Ink.Layer layer:page.layers)check(counts.getOrDefault(layer.id,0)==page.strokes.stream().filter(s->s.layer.equals(layer.id)).count(),"layer count equality");
            for(String query:new String[]{"", "глава", "αβ σ", "нет", "текст /"}){StringBuilder expected=new StringBuilder(page.bookmark);for(Ink.Stroke s:page.strokes)if(s.tool.equals("text")&&page.visible(s))expected.append(' ').append(s.text);check(NotebookQueries.matches(page,query)==(query.isEmpty()||expected.toString().toLowerCase(Locale.ROOT).contains(query)),"navigator search equality");}
            Predicate<Ink.Stroke> eligible=s->page.visible(s)&&s.tool.equals("pen")&&s.cuts.isEmpty()&&!s.points.isEmpty();NotebookQueries.SampleCandidates candidates=new NotebookQueries.SampleCandidates(page,eligible);
            for(int n=0;n<16;n++){float l=n*50,t=n*25,r=l+100,b=t+100;List<Ink.Stroke> before=new ArrayList<>(),after=new ArrayList<>();for(Ink.Stroke s:page.strokes)if(eligible.test(s)){float[] q=s.bounds();if(!((q[0]+q[2])/2<l||(q[0]+q[2])/2>r||(q[1]+q[3])/2<t||(q[1]+q[3])/2>b))before.add(s);}for(int i=0;i<candidates.strokes.size();i++)if(candidates.in(i,l,t,r,b))after.add(candidates.strokes.get(i));check(before.equals(after),"candidate reuse preserves exact order and membership");}
        }
    }
    interface Job {void run()throws Exception;}
    static double median(List<Double> values){Collections.sort(values);return values.get(values.size()/2);}
    static void benchmark(String name,Job baseline,Job candidate)throws Exception{
        baseline.run();candidate.run();List<Double> a=new ArrayList<>(),b=new ArrayList<>();
        for(int i=0;i<5;i++){if(i%2==0){long t=System.nanoTime();baseline.run();a.add((System.nanoTime()-t)/1e6);t=System.nanoTime();candidate.run();b.add((System.nanoTime()-t)/1e6);}else{long t=System.nanoTime();candidate.run();b.add((System.nanoTime()-t)/1e6);t=System.nanoTime();baseline.run();a.add((System.nanoTime()-t)/1e6);}}
        double x=median(a),y=median(b);System.out.printf(Locale.ROOT,"%s baseline=%.3f ms candidate=%.3f ms ratio=%.2fx%n",name,x,y,x/y);
    }
    static void generatedPng(File file)throws Exception{int side=1100;BufferedImage image=new BufferedImage(side,side,BufferedImage.TYPE_INT_RGB);Random rand=new Random(19);for(int y=0;y<side;y++)for(int x=0;x<side;x++)image.setRGB(x,y,rand.nextInt());check(ImageIO.write(image,"png",file),"valid PNG fixture generated");}
    public static void main(String[] args)throws Exception{
        File output=new File(args[0]);output.mkdirs();FolioStreams.Assets assets=name->new File(output,name);
        transferTests();fingerprintTests(output,assets);generatedPng(assets.resolve("sample.png"));
        Ink.Doc small=doc(40);small.pages.get(1).background="sample.png";small.pages.get(2).background="sample.png";
        File legacy=new File(output,"before.folio"),candidate=new File(output,"after.folio");try(OutputStream stream=new FileOutputStream(legacy)){legacyArchive(small,stream,assets);}try(OutputStream stream=new FileOutputStream(candidate)){FolioStreams.exportArchive(small,stream,assets);}zipCompare(legacy,candidate);
        System.out.printf(Locale.ROOT,"Valid PNG / archive bytes before=%d after=%d, lossless entry-by-entry equality%n",legacy.length(),candidate.length());
        for(int size:new int[]{10000,50000}){Ink.Doc doc=doc(size);queryTests(doc);doc.pages.get(0).background="sample.png";
            Sink baseline=new Sink(),after=new Sink();legacyWrite(doc,baseline);FolioStreams.writeDocument(doc,after);check(baseline.length==after.length,"same JSON size");
            benchmark(size+" strokes, 5 pages, 64 layers: JSON",()->{Sink s=new Sink();legacyWrite(doc,s);blackhole+=s.length;},()->{Sink s=new Sink();FolioStreams.writeDocument(doc,s);blackhole+=s.length;});
            File largeBefore=new File(output,"before-"+size+".folio"),largeAfter=new File(output,"after-"+size+".folio");
            try(OutputStream stream=new FileOutputStream(largeBefore)){legacyArchive(doc,stream,assets);}try(OutputStream stream=new FileOutputStream(largeAfter)){FolioStreams.exportArchive(doc,stream,assets);}zipCompare(largeBefore,largeAfter);largeBefore.delete();largeAfter.delete();
            baseline=new Sink();after=new Sink();legacyArchive(doc,baseline,assets);FolioStreams.exportArchive(doc,after,assets);System.out.printf(Locale.ROOT,"Archive bytes before=%d after=%d sink calls before=%d after=%d%n",baseline.length,after.length,baseline.writes,after.writes);
            benchmark(size+" strokes + PNG: streaming .folio",()->{Sink s=new Sink();legacyArchive(doc,s,assets);blackhole+=s.length;},()->{Sink s=new Sink();FolioStreams.exportArchive(doc,s,assets);blackhole+=s.length;});
            benchmark(size+" strokes: count all layers",()->{long n=0;for(Ink.Page p:doc.pages)for(Ink.Layer l:p.layers)n+=p.strokes.stream().filter(s->s.layer.equals(l.id)).count();blackhole+=n;},()->{long n=0;for(Ink.Page p:doc.pages)for(int count:NotebookQueries.layerCounts(p).values())n+=count;blackhole+=n;});
            benchmark(size+" strokes: unfiltered notebook navigator",()->{for(Ink.Page p:doc.pages){StringBuilder text=new StringBuilder(p.bookmark);for(Ink.Stroke s:p.strokes)if(s.tool.equals("text")&&p.visible(s))text.append(' ').append(s.text);blackhole+=text.length();}},()->{for(Ink.Page p:doc.pages)blackhole+=NotebookQueries.matches(p,"")?1:0;});
            long start=System.nanoTime();PdfExportFingerprint keys=new PdfExportFingerprint(assets);for(Ink.Page p:doc.pages)blackhole+=keys.page(p).length();System.out.printf(Locale.ROOT,"Stable content PDF hash %d strokes %.3f ms (CPU+PNG reading; not native PDF export)%n",size,(System.nanoTime()-start)/1e6);
        }
        byte[] payload=new byte[32*1024*1024];new Random(88).nextBytes(payload);
        benchmark("32MiB provider copy",()->{Sink s=new Sink();s.write(legacyRead(new ByteArrayInputStream(payload),payload.length));blackhole+=s.length;},()->{Sink s=new Sink();FolioStreams.copyBounded(new ByteArrayInputStream(payload),s,payload.length,new byte[FolioStreams.BUFFER_BYTES]);blackhole+=s.length;});
        System.out.println("PASS "+checks+" assertions; desktop JVM only, Android rendering/export not measured.");
    }
}
