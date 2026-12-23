package ru.folio.notes;
import java.util.*;

public final class CanvasIncrementalTests {
    static int checks;
    static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);checks++;}
    static Ink.Stroke make(float x,float y,String layer){Ink.Stroke s=new Ink.Stroke();s.layer=layer;s.points.add(new Ink.Pt(x,y,1,0,0));s.points.add(new Ink.Pt(x+2,y+2,1,0,0));return s;}
    public static void main(String[] args){
        Random random=new Random(412);SpatialIndex index=new SpatialIndex();Ink.Page page=new Ink.Page();
        for(int i=1;i<64;i++){Ink.Layer l=new Ink.Layer();l.id="layer-"+i;l.visible=i%9!=0;l.locked=i%11==0;page.layers.add(l);}
        for(int i=0;i<10000;i++){Ink.Stroke s=make(random.nextInt(1024),random.nextInt(1024),page.layers.get(random.nextInt(64)).id);page.strokes.add(s);}
        page.order();for(int i=0;i<page.strokes.size();i++)index.add(page.strokes.get(i),i);
        IdentityHashMap<Ink.Stroke,StrokeChunks> old=new IdentityHashMap<>();for(Ink.Stroke s:page.strokes)old.put(s,index.entries.get(s).geometry);
        for(int i=0;i<120;i++)page.strokes.add(make(random.nextInt(1024),random.nextInt(1024),page.layers.get(random.nextInt(64)).id));
        page.order();index.reorderAndAddNew(page.strokes);check(index.entries.size()==10120,"all old and new entries indexed");
        for(int i=0;i<page.strokes.size();i++){Ink.Stroke s=page.strokes.get(i);SpatialIndex.Entry e=index.entries.get(s);check(e.order==i,"stable painter index");if(old.containsKey(s))check(e.geometry==old.get(s),"unmodified geometry reused");}
        for(int i=0;i<100;i++){float l=random.nextInt(1024)-20,t=random.nextInt(1024)-20,r=l+300,b=t+300;ArrayList<Ink.Stroke> expect=new ArrayList<>();for(Ink.Stroke s:page.strokes)if(CanvasViewport.overlaps(s.bounds(),l,t,r,b))expect.add(s);check(index.query(l,t,r,b).equals(expect),"incremental order equals full rebuild");}
        ArrayList<Ink.Stroke> candidates=index.query(-100,-100,2000,2000);HashSet<Ink.Stroke> selected=new HashSet<>(),hidden=new HashSet<>();for(Ink.Stroke s:candidates){if(random.nextBoolean())selected.add(s);if(random.nextInt(10)==0)hidden.add(s);}
        ArrayList<Integer> ranks=new ArrayList<>();for(int i=0;i<64;i++)if(i%3!=0)ranks.add(i);
        List<ArrayList<Ink.Stroke>> actual=SelectionLayerBands.group(page,candidates,selected,hidden,ranks);
        for(int i=0;i<ranks.size();i++){ArrayList<Ink.Stroke> want=new ArrayList<>();for(Ink.Stroke s:candidates)if(selected.contains(s)&&!hidden.contains(s)&&page.visible(s)&&page.rank(s.layer)==ranks.get(i))want.add(s);check(actual.get(i).equals(want),"single query grouping equals old per-layer sequence");}
        // The inverse source box contains selected marks initially outside the screen;
        // the budget fallback must draw those too while preserving all higher marks.
        List<Ink.Stroke> visible=index.query(0,0,500,700),moved=index.query(500,0,1000,700);
        ArrayList<Ink.Stroke> originalStack=new ArrayList<>();for(Ink.Stroke s:visible)if(page.visible(s)&&!hidden.contains(s)&&page.rank(s.layer)>=25)originalStack.add(s);
        HashSet<Ink.Stroke> union=new HashSet<>(originalStack);for(Ink.Stroke s:moved)if(selected.contains(s)&&!hidden.contains(s)&&page.visible(s))union.add(s);
        ArrayList<Ink.Stroke> expectedMove=new ArrayList<>();for(Ink.Stroke s:page.strokes)if(union.contains(s))expectedMove.add(s);
        check(SelectionLayerBands.mergeMoving(page,index,originalStack,moved,selected,hidden).equals(expectedMove),"direct moving fallback includes inside and offscreen selected marks, exact stacking");
        // Cached rank bands place every fixed mark of the same layer AFTER all
        // moving marks. Detect exactly when that would invert original order,
        // even if the selected source starts outside the viewport.
        for(int pass=0;pass<150;pass++){
            HashSet<Ink.Stroke> sel=new HashSet<>(),hide=new HashSet<>();ArrayList<Ink.Stroke> vis=new ArrayList<>();
            for(int i=0;i<80;i++){Ink.Stroke s=page.strokes.get(random.nextInt(page.strokes.size()));if(random.nextBoolean())sel.add(s);if(random.nextBoolean())vis.add(s);if(random.nextInt(10)==0)hide.add(s);}
            boolean conflict=false;for(Ink.Stroke f:vis)if(!sel.contains(f)&&!hide.contains(f)&&page.visible(f))for(Ink.Stroke m:sel)if(!hide.contains(m)&&page.visible(m)&&page.rank(f.layer)==page.rank(m.layer)&&index.entries.get(f).order<index.entries.get(m).order)conflict=true;
            check(SelectionLayerBands.requiresPainterFallback(page,index,vis,sel,hide)==conflict,"same-layer order guard matches exhaustive conflict pair reference");
        }
        Ink.Stroke fixed=page.strokes.get(0),later=page.strokes.get(1);check(fixed.layer.equals(later.layer),"fixture same rank");
        check(SelectionLayerBands.requiresPainterFallback(page,index,Arrays.asList(fixed),Collections.singleton(later),Collections.emptySet()),"moving offscreen later mark must remain above earlier fixed mark");
        check(!SelectionLayerBands.requiresPainterFallback(page,index,Arrays.asList(later),Collections.singleton(fixed),Collections.emptySet()),"safe cached rank-band order remains fast");
        Ink.Stroke negative=make(5,5,"base");index.add(negative,-1);ArrayList<Ink.Stroke> full=index.query(-100,-100,2000,2000);check(full.get(0)==negative&&full.size()==10121,"dense query retains negative order slot");index.remove(negative);
        for(int i=0;i<100;i++){Ink.Stroke s=page.strokes.get(i);Ink.Stroke copy=s.cut(1,2,3);copy.action="changed-"+i;index.replaceMask(s,copy);check(index.entries.get(copy).geometry==old.get(s)||!old.containsKey(s),"mask alias keeps original indexed geometry");check(!index.entries.containsKey(s)&&index.actions.get(copy.action).contains(copy),"mask identity and replacement action updated");page.strokes.set(i,copy);}
        check(index.query(-100,-100,2000,2000).equals(page.strokes),"all mask replacements retain order");
        System.out.println("PASS "+checks+" incremental layer/index/selection assertions");
    }
}
