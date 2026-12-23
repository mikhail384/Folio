package ru.folio.notes;
import java.util.*;

/** Production geometry/index/history under dense synthetic overlap. No Android draw claims. */
public final class DenseEraserPerformanceTests {
    static int checks;
    static volatile long sink;
    static void check(boolean yes,String name){if(!yes)throw new AssertionError(name);checks++;}
    static Ink.Stroke marker(int i,int points){Ink.Stroke s=new Ink.Stroke();s.tool="marker";s.width=20;s.action="g"+(i/4);for(int j=0;j<points;j++)s.points.add(new Ink.Pt(j*2,100+(i%9)*.3f,.9f,.1f,(j%7)*.004f));return s;}
    static double median(Runnable work){long[] t=new long[5];work.run();for(int i=0;i<t.length;i++){long start=System.nanoTime();work.run();t[i]=System.nanoTime()-start;}Arrays.sort(t);return t[2]/1e6;}
    static void dense(int count){
        Ink.Page page=new Ink.Page();Ink.Layer locked=new Ink.Layer();locked.id="locked";locked.locked=true;page.layers.add(locked);
        SpatialIndex index=new SpatialIndex();for(int i=0;i<count;i++){Ink.Stroke s=marker(i,16);if(i%10==0)s.layer=locked.id;page.strokes.add(s);}page.order();for(int i=0;i<count;i++)index.add(page.strokes.get(i),i);
        ArrayList<Ink.Stroke> candidates=index.query(0,80,40,130);check(candidates.size()==count,"all overlapping marker bounds visible");
        double cached=median(()->{for(Ink.Stroke s:candidates)if(index.entries.get(s).geometry.sweep(s,15,100,16,101,8,true))sink++;});
        int oldBuilds=StrokeChunks.MARKERS.get().builds;long expected=0,actual=0;for(Ink.Stroke s:candidates)if(index.entries.get(s).geometry.sweep(s,15,100,16,101,8,false))actual++;
        check(StrokeChunks.MARKERS.get().builds==oldBuilds,"dense miss pass creates no retained marker meshes");
        for(Ink.Stroke s:candidates)if(index.entries.get(s).geometry.sweep(s,15,100,16,101,8,true))expected++;
        check(expected==actual,"identical cached/streamed exact hits");
        double streamed=median(()->{for(Ink.Stroke s:candidates)if(index.entries.get(s).geometry.sweep(s,15,100,16,101,8,false))sink++;});
        Ink.History history=new Ink.History();history.before(page);ArrayList<Ink.Stroke> old=new ArrayList<>(page.strokes);long start=System.nanoTime();int erased=0;
        Ink.Cut cut=new Ink.Cut(15,100,8,16,101);
        for(Ink.Stroke s:candidates)if(page.editable(s)&&index.entries.get(s).geometry.sweep(s,cut.x,cut.y,cut.z,cut.w,cut.r,false)){
            SpatialIndex.Entry e=index.entries.get(s);Ink.Stroke next=s.maskCopy();check(next.points==s.points&&next.cuts!=s.cuts,"unchanged committed coordinates shared, cuts private");page.strokes.set(e.order,next);index.replaceMask(s,next);EraserDamage.append(next.cuts,cut);erased++;
        }
        double transaction=(System.nanoTime()-start)/1e6;check(erased>0,"vector edits applied");
        for(Ink.Stroke s:old)check(s.cuts.isEmpty(),"undo snapshot not mutated");for(Ink.Stroke s:page.strokes)if(!page.editable(s))check(s.cuts.isEmpty(),"protected layer remains unchanged");
        Ink.Page undone=history.undo(page);check(undone.strokes.equals(old),"undo restores complete old identities and masks");Ink.Page redone=history.redo(undone);check(redone.strokes.equals(page.strokes),"redo restores complete transaction");
        check(index.query(0,80,40,130).equals(redone.strokes),"mask updates retain painter order");Ink.Stroke original=redone.strokes.get(0),copy=original.copy();copy.points.clear();check(!original.points.isEmpty(),"ordinary transform/copy still independently mutable");
        check(StrokeChunks.MARKERS.get().floats<=StrokeChunks.MarkerMeshes.MAX_FLOATS,"bounded retained marker mesh memory");
        System.out.printf(Locale.ROOT,"%,d overlapping x16-point strokes: cached miss-prone sweep %.3f ms, exact streaming %.3f ms, full mask transaction %.3f ms, %,d edited, %,d retained mesh floats%n",count,cached,streamed,transaction,erased,StrokeChunks.MARKERS.get().floats);
        StrokeChunks.MARKERS.get().clear();
    }
    static boolean reference(Ink.Stroke s,float x,float y,float z,float w,float radius){int n=Math.max(1,(int)Math.ceil(Ink.dist(x,y,z,w)/Math.max(2,radius/2)));for(int i=0;i<=n;i++)if(s.hit(x+(z-x)*i/n,y+(w-y)*i/n,radius))return true;return false;}
    static void longShapes(){Random random=new Random(4711);for(String tool:new String[]{"rect","ellipse"})for(int i=0;i<2000;i++){
        Ink.Stroke s=new Ink.Stroke();s.tool=tool;s.width=2+(i%10);s.points.add(new Ink.Pt(-20,-20,1,0,0));s.points.add(new Ink.Pt(20,25,1,0,0));if(i%3==0)s.cuts.add(new Ink.Cut(20,3,7));
        float x=random.nextFloat()*1500-750,y=random.nextFloat()*1500-750,z=random.nextFloat()*1500-750,w=random.nextFloat()*1500-750,r=random.nextFloat()*12;
        check(new StrokeChunks(s).sweep(s,x,y,z,w,r)==reference(s,x,y,z,w,r),"clipped shape sweep retains legacy sample hits");
    }
        Ink.Stroke s=new Ink.Stroke();s.tool="rect";s.points.add(new Ink.Pt(-20,-20,1,0,0));s.points.add(new Ink.Pt(20,20,1,0,0));StrokeChunks geometry=new StrokeChunks(s);
        long[] range=StrokeChunks.shapeSampleRange(-1e9f,0,1e9f,0,2,geometry.bounds,1_000_000_000);check(range[1]-range[0]<10_000,"billion-sample sweep clipped to bounded local interval");check(geometry.sweep(s,-1e9f,0,1e9f,0,2),"long sweep still reaches rectangle");
        Ink.Stroke giant=new Ink.Stroke();giant.tool="rect";giant.points.add(new Ink.Pt(-10_000_000,-10_000_000,1,0,0));giant.points.add(new Ink.Pt(10_000_000,10_000_000,1,0,0));StrokeChunks outline=new StrokeChunks(giant);
        long start=System.nanoTime();for(int i=0;i<1000;i++)check(!outline.sweep(giant,-9_900_000,0,9_900_000,0,2.5f),"swept interior far from outline must miss");double ms=(System.nanoTime()-start)/1e6;System.out.printf(Locale.ROOT,"1,000 giant-rectangle interior rejects %.3f ms (desktop only)%n",ms);
        check(outline.sweep(giant,-9_900_000,-10_000_000,-9_899_900,-10_000_000,2.5f),"giant outline near edge still hits");
    }
    static void markerParity(){Random random=new Random(789);for(int i=0;i<200;i++){Ink.Stroke s=marker(i,80);if(i%2==0)s=s.translated(9_000_000,-9_000_000);StrokeChunks g=new StrokeChunks(s);for(int j=0;j<10;j++){float x=s.points.get(0).x+random.nextFloat()*200-20,y=s.points.get(0).y+random.nextFloat()*60-30,z=x+random.nextFloat()*20,w=y+random.nextFloat()*20,r=random.nextFloat()*14;StrokeChunks.MARKERS.get().clear();boolean streamed=g.sweep(s,x,y,z,w,r,false);check(streamed==g.sweep(s,x,y,z,w,r,true),"streamed mesh matches cached at ordinary and far world coordinates");}}
    }
    public static void main(String[] args){longShapes();markerParity();dense(10_000);dense(50_000);System.out.println("PASS "+checks+" dense-erasure geometry/history assertions; desktop JVM only");}
}
