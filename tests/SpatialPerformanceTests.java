package ru.folio.notes;

import java.util.*;

/** Full production index / stable layer-order benchmark. No Android graphics or JSON calls. */
public final class SpatialPerformanceTests {
    static int checks;
    static volatile long sink;
    static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);checks++;}
    static Ink.Stroke make(float x,float y,float z,float w,int i){Ink.Stroke s=new Ink.Stroke();s.action="a"+(i/4);s.width=3;s.points.add(new Ink.Pt(x,y,1,0,0));s.points.add(new Ink.Pt(z,w,1,0,0));return s;}
    static void equal(SpatialIndex index,List<Ink.Stroke> strokes,float l,float t,float r,float b){ArrayList<Ink.Stroke> expected=new ArrayList<>();for(Ink.Stroke s:strokes)if(CanvasViewport.overlaps(s.bounds(),l,t,r,b))expected.add(s);check(index.query(l,t,r,b).equals(expected),"same strokes, identity and stacking as exhaustive reference");}
    static double median(Runnable work){for(int i=0;i<5;i++)work.run();long[] times=new long[9];for(int i=0;i<times.length;i++){long start=System.nanoTime();work.run();times[i]=System.nanoTime()-start;}Arrays.sort(times);return times[4]/1e6;}
    static void test(int count){
        SpatialIndex dense=new SpatialIndex();ArrayList<Ink.Stroke> strokes=new ArrayList<>();Random random=new Random(9876);
        for(int i=0;i<count;i++){float x=random.nextFloat()*1500-500,y=random.nextFloat()*1600-500;Ink.Stroke s=make(x,y,x+40,y+12,i);strokes.add(s);dense.add(s,i);}
        equal(dense,strokes,-500,-500,1050,1150);equal(dense,strokes,-200,-100,200,300);equal(dense,strokes,-100000,-100000,100000,100000);
        for(int i=0;i<60;i++){float x=random.nextFloat()*1550-550,y=random.nextFloat()*1700-550;equal(dense,strokes,x,y,x+400,y+300);}
        double full=median(()->{for(int i=0;i<15;i++){List<Ink.Stroke> found=dense.query(-500,-500,1050,1150);sink+=found.size();}});
        double local=median(()->{for(int i=0;i<60;i++){float x=i*20-500,y=i*15-500;sink+=dense.query(x,y,x+220,y+200).size();}});
        // Each replacement changes only a mask, never geometry, layer or painter order.
        ArrayList<Ink.Stroke> replacements=new ArrayList<>();for(int i=0;i<500;i++){Ink.Stroke s=strokes.get(i);Ink.Stroke next=s.cut(1,2,3);replacements.add(next);}
        double edit=median(()->{for(int i=0;i<500;i++)dense.replaceMask(strokes.get(i),replacements.get(i));for(int i=0;i<500;i++)dense.replaceMask(replacements.get(i),strokes.get(i));});
        for(int i=0;i<500;i++)dense.replaceMask(strokes.get(i),replacements.get(i));for(int i=0;i<500;i++)strokes.set(i,replacements.get(i));equal(dense,strokes,-500,-500,1050,1150);
        Ink.Page page=new Ink.Page();for(int i=1;i<64;i++){Ink.Layer layer=new Ink.Layer();layer.id="L"+i;page.layers.add(layer);}ArrayList<Ink.Stroke> unsorted=new ArrayList<>(strokes);
        for(Ink.Stroke s:unsorted){int layer=random.nextInt(65);s.layer=layer==0?"base":layer==64?"missing":"L"+layer;}
        ArrayList<Ink.Stroke> expected=new ArrayList<>(unsorted);expected.sort((a,b)->Integer.compare(page.rank(a.layer),page.rank(b.layer)));
        double ordering=median(()->{page.strokes.clear();page.strokes.addAll(unsorted);page.order();sink+=page.strokes.size();});check(page.strokes.equals(expected),"stable layers incl. unknown layer fallback");
        System.out.printf(Locale.ROOT,"%,d strokes: medians 15 full queries %.3f ms, 60 local queries %.3f ms, 1000 mask replacements %.3f ms, 64-layer reordering %.3f ms%n",count,full,local,edit,ordering);
    }
    public static void main(String[] args){test(10_000);test(50_000);System.out.println("PASS "+checks+" large-canvas assertions, checksum "+sink+"; desktop JVM only");}
}
