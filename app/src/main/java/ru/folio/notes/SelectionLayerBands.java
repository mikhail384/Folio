package ru.folio.notes;

import java.util.*;

/** Group a single painter-ordered spatial query into unchanged per-layer selection bands. */
final class SelectionLayerBands {
    private SelectionLayerBands(){}
    static List<ArrayList<Ink.Stroke>> group(Ink.Page page,Collection<Ink.Stroke> candidates,Set<Ink.Stroke> selected,Set<Ink.Stroke> hidden,List<Integer> ranks){
        ArrayList<ArrayList<Ink.Stroke>> result=new ArrayList<>(ranks.size());
        for(int i=0;i<ranks.size();i++)result.add(new ArrayList<>());
        HashMap<String,Integer> layerRanks=new HashMap<>();
        for(int i=0;i<page.layers.size();i++)layerRanks.putIfAbsent(page.layers.get(i).id,i);
        for(Ink.Stroke stroke:candidates){
            if(!selected.contains(stroke)||hidden.contains(stroke))continue;
            int rank=layerRanks.getOrDefault(stroke.layer,0);
            if(!page.layers.get(rank).visible)continue;
            int band=Collections.binarySearch(ranks,rank);if(band>=0)result.get(band).add(stroke);
        }
        return result;
    }
    /** A cached rank band places ALL fixed marks above the moving marks of that
     * rank. It is exact only when every visible fixed mark is later in painter
     * order than every selected mark of that same layer (also offscreen sources). */
    static boolean requiresPainterFallback(Ink.Page page,SpatialIndex index,Collection<Ink.Stroke> visible,Set<Ink.Stroke> selected,Set<Ink.Stroke> hidden){
        HashMap<Integer,Integer> lastSelected=new HashMap<>();
        HashMap<String,Integer> layerRanks=new HashMap<>();for(int i=0;i<page.layers.size();i++)layerRanks.putIfAbsent(page.layers.get(i).id,i);
        for(Ink.Stroke stroke:selected){SpatialIndex.Entry entry=index.entries.get(stroke);if(entry==null||hidden.contains(stroke))continue;int rank=layerRanks.getOrDefault(stroke.layer,0);if(page.layers.get(rank).visible)lastSelected.merge(rank,entry.order,Math::max);}
        for(Ink.Stroke stroke:visible){if(selected.contains(stroke)||hidden.contains(stroke))continue;int rank=layerRanks.getOrDefault(stroke.layer,0);Integer last=lastSelected.get(rank);SpatialIndex.Entry entry=index.entries.get(stroke);if(last!=null&&entry!=null&&entry.order<last)return true;}
        return false;
    }
    /** Direct-render fallback includes selected marks that start outside the viewport
     * but whose transformed geometry enters it. Merge in original painter order. */
    static List<Ink.Stroke> mergeMoving(Ink.Page page,SpatialIndex index,List<Ink.Stroke> originalStack,List<Ink.Stroke> movedCandidates,Set<Ink.Stroke> selected,Set<Ink.Stroke> hidden){
        ArrayList<Ink.Stroke> moved=new ArrayList<>();for(Ink.Stroke s:movedCandidates)if(selected.contains(s)&&!hidden.contains(s)&&page.visible(s))moved.add(s);
        ArrayList<Ink.Stroke> result=new ArrayList<>(originalStack.size()+moved.size());int a=0,b=0;
        while(a<originalStack.size()&&b<moved.size()){
            Ink.Stroke old=originalStack.get(a),next=moved.get(b);
            if(old==next){result.add(old);a++;b++;continue;}
            if(index.entries.get(old).order<index.entries.get(next).order){result.add(old);a++;}else{result.add(next);b++;}
        }
        while(a<originalStack.size())result.add(originalStack.get(a++));while(b<moved.size())result.add(moved.get(b++));return result;
    }
}
