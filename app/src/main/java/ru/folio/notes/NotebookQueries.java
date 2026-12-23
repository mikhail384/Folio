package ru.folio.notes;

import java.util.*;
import java.util.function.Predicate;

/** Derived view data for one refresh; no stale indexes or persistent mutable caches. */
final class NotebookQueries {
    private NotebookQueries(){}
    static Map<String,Integer> layerCounts(Ink.Page page){
        Map<String,Integer> counts=new HashMap<>();
        for(Ink.Stroke stroke:page.strokes)counts.merge(stroke.layer,1,Integer::sum);
        return counts;
    }
    static boolean matches(Ink.Page page,String lowercaseQuery){
        if(lowercaseQuery.isEmpty())return true; // No ink scans to open an unfiltered navigator.
        StringBuilder text=new StringBuilder(page.bookmark);
        for(Ink.Stroke s:page.strokes)if(s.tool.equals("text")&&page.visible(s))text.append(' ').append(s.text);
        return text.toString().toLowerCase(Locale.ROOT).contains(lowercaseQuery);
    }
    static final class SampleCandidates {
        final ArrayList<Ink.Stroke> strokes=new ArrayList<>();
        final float[] centers;
        SampleCandidates(Ink.Page page,Predicate<Ink.Stroke> allowed){
            // Caller creates this only for the current request, so no mutation or stale geometry.
            centers=new float[page.strokes.size()*2];
            int i=0;
            for(Ink.Stroke s:page.strokes)if(allowed.test(s)){
                float[] bounds=s.bounds();centers[i++]=(bounds[0]+bounds[2])/2;centers[i++]=(bounds[1]+bounds[3])/2;
                strokes.add(s);
            }
        }
        boolean in(int index,float l,float t,float r,float b){
            float x=centers[index*2],y=centers[index*2+1];
            return !(x<l||x>r||y<t||y>b);
        }
    }
}
