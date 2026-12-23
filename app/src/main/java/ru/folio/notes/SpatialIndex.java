package ru.folio.notes;

import java.util.*;

/** Two sparse grids keep both close-up edits and large overviews selective. */
final class SpatialIndex {
    static final int CELL=256,COARSE=8192,MAX_CELLS=256,MAX_QUERY_CELLS=4096;
    static final class Entry {
        Ink.Stroke stroke;final float[] bounds;int order;long seen;final boolean large,coarseLarge;final StrokeChunks geometry;
        Entry(Ink.Stroke s,int order,boolean large,boolean coarseLarge,StrokeChunks geometry){stroke=s;bounds=geometry.bounds;this.order=order;this.large=large;this.coarseLarge=coarseLarge;this.geometry=geometry;}
    }
    final HashMap<Long,HashSet<Entry>> cells=new HashMap<>(),coarseCells=new HashMap<>();
    final IdentityHashMap<Ink.Stroke,Entry> entries=new IdentityHashMap<>();
    final HashMap<String,HashSet<Ink.Stroke>> actions=new HashMap<>();
    final HashSet<Ink.Stroke> large=new HashSet<>(),coarseLarge=new HashSet<>();
    final ArrayList<Entry> ordered=new ArrayList<>();
    private long queryRevision;
    int lastCandidates;
    int cell(float value){return cell(value,CELL);}
    private int cell(float value,int size){return (int)Math.floor(value/size);}
    private long count(float[] b,int size){long w=(long)cell(b[2],size)-cell(b[0],size)+1,h=(long)cell(b[3],size)-cell(b[1],size)+1;if(w<=0||h<=0||w>MAX_CELLS||h>MAX_CELLS)return MAX_CELLS+1;return w*h;}
    private void place(HashMap<Long,HashSet<Entry>> grid,Entry entry,float[] b,int size,boolean add){
        int l=cell(b[0],size),t=cell(b[1],size),r=cell(b[2],size),bottom=cell(b[3],size);
        for(long y=t;y<=bottom;y++)for(long x=l;x<=r;x++){
            long key=CanvasViewport.key((int)x,(int)y);
            if(add)grid.computeIfAbsent(key,k->new HashSet<>()).add(entry);
            else {HashSet<Entry> set=grid.get(key);if(set!=null){set.remove(entry);if(set.isEmpty())grid.remove(key);}}
        }
    }
    void clear(){cells.clear();coarseCells.clear();entries.clear();large.clear();coarseLarge.clear();actions.clear();ordered.clear();lastCandidates=0;}
    private void setOrder(Entry entry,int index){if(index<0)return;while(ordered.size()<=index)ordered.add(null);ordered.set(index,entry);}
    void add(Ink.Stroke s,int order){remove(s);if(s.points.isEmpty())return;StrokeChunks geometry=new StrokeChunks(s);float[] b=geometry.bounds;boolean big=count(b,CELL)>MAX_CELLS,coarseBig=count(b,COARSE)>MAX_CELLS;Entry e=new Entry(s,order,big,coarseBig,geometry);entries.put(s,e);setOrder(e,order);actions.computeIfAbsent(s.action,k->new HashSet<>()).add(s);if(big)large.add(s);else place(cells,e,b,CELL,true);if(coarseBig)coarseLarge.add(s);else place(coarseCells,e,b,COARSE,true);}
    void remove(Ink.Stroke s){Entry e=entries.remove(s);if(e==null)return;HashSet<Ink.Stroke> group=actions.get(s.action);if(group!=null){group.remove(s);if(group.isEmpty())actions.remove(s.action);}if(e.order>=0&&e.order<ordered.size()&&ordered.get(e.order)==e)ordered.set(e.order,null);if(e.large)large.remove(s);else place(cells,e,e.bounds,CELL,false);if(e.coarseLarge)coarseLarge.remove(s);else place(coarseCells,e,e.bounds,COARSE,false);}
    // Mask replacement changes only the stroke identity. Geometry and grid memberships stay valid.
    void replaceMask(Ink.Stroke old,Ink.Stroke next){
        if(old==next)return;Entry e=entries.remove(old);if(e==null)return;
        HashSet<Ink.Stroke> group=actions.get(old.action);
        if(group!=null){group.remove(old);if(group.isEmpty()&&!old.action.equals(next.action))actions.remove(old.action);}
        e.stroke=next;entries.put(next,e);setOrder(e,e.order);
        actions.computeIfAbsent(next.action,k->new HashSet<>()).add(next);
        if(e.large){large.remove(old);large.add(next);}
        if(e.coarseLarge){coarseLarge.remove(old);coarseLarge.add(next);}
    }
    void reorder(java.util.List<Ink.Stroke> strokes){ordered.clear();for(int i=0;i<strokes.size();i++){Entry e=entries.get(strokes.get(i));ordered.add(e);if(e!=null)e.order=i;}}
    /** Existing strokes remain indexed; only newly appended identities need geometry construction.
     * Call after stable layer ordering, while the page has only gained strokes. */
    void reorderAndAddNew(List<Ink.Stroke> strokes){
        reorder(strokes);for(int i=0;i<strokes.size();i++)if(ordered.get(i)==null)add(strokes.get(i),i);
    }
    private void candidate(Entry e,long revision,ArrayList<Entry> found){if(e!=null&&e.seen!=revision){e.seen=revision;found.add(e);}}
    private void candidates(Set<Entry> set,long revision,ArrayList<Entry> found){if(set!=null)for(Entry e:set)candidate(e,revision,found);}
    private void largeCandidates(Set<Ink.Stroke> set,long revision,ArrayList<Entry> found){for(Ink.Stroke stroke:set)candidate(entries.get(stroke),revision,found);}
    ArrayList<Ink.Stroke> query(float l,float t,float r,float b){
        // The index belongs to the canvas thread. A generation mark deduplicates entries
        // without allocating a temporary hash table for every stylus sample / tile.
        if(++queryRevision==0){for(Entry e:entries.values())e.seen=0;queryRevision=1;}
        long revision=queryRevision;ArrayList<Entry> found=new ArrayList<>();int x1=cell(l),y1=cell(t),x2=cell(r),y2=cell(b);
        long width=(long)x2-x1+1,height=(long)y2-y1+1;
        if(width>0&&height>0&&width<=MAX_QUERY_CELLS&&height<=MAX_QUERY_CELLS&&width*height<=MAX_QUERY_CELLS){
            largeCandidates(large,revision,found);for(long y=y1;y<=y2;y++)for(long x=x1;x<=x2;x++){candidates(cells.get(CanvasViewport.key((int)x,(int)y)),revision,found);}
        }else{
            int cx1=cell(l,COARSE),cy1=cell(t,COARSE),cx2=cell(r,COARSE),cy2=cell(b,COARSE);long cw=(long)cx2-cx1+1,ch=(long)cy2-cy1+1;
            largeCandidates(coarseLarge,revision,found);
            if(cw>0&&ch>0&&cw<=MAX_QUERY_CELLS&&ch<=MAX_QUERY_CELLS&&cw*ch<=Math.min((long)MAX_QUERY_CELLS,Math.max(64L,coarseCells.size()*2L))){
                for(long y=cy1;y<=cy2;y++)for(long x=cx1;x<=cx2;x++){candidates(coarseCells.get(CanvasViewport.key((int)x,(int)y)),revision,found);}
            }else for(Map.Entry<Long,HashSet<Entry>> item:coarseCells.entrySet()){
                int x=(int)(item.getKey()>>32),y=(int)(long)item.getKey();if(x>=cx1&&x<=cx2&&y>=cy1&&y<=cy2)candidates(item.getValue(),revision,found);
            }
        }
        lastCandidates=found.size();ArrayList<Ink.Stroke> result=new ArrayList<>(found.size());
        if(found.size()>=1024&&(long)found.size()*4>=ordered.size()){
            // Dense views have a natural painter order. Avoid a comparison sort unless
            // exceptional negative/duplicate order slots require it.
            int represented=0;for(Entry e:ordered)if(e!=null&&e.seen==revision){represented++;if(CanvasViewport.overlaps(e.bounds,l,t,r,b))result.add(e.stroke);}
            if(represented==found.size())return result;
            result.clear();
        }
        // Nearby cells may contain many marks outside the actual viewport. Do not
        // sort those false positives: compact to intersecting entries first.
        found.removeIf(e->!CanvasViewport.overlaps(e.bounds,l,t,r,b));
        found.sort((a,z)->Integer.compare(a.order,z.order));
        for(Entry e:found)result.add(e.stroke);return result;
    }
}
