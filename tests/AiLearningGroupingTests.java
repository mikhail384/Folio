package ru.folio.notes;

import java.util.*;

/** Host-runnable deterministic grouping tests; no JSON runtime/Android UI/network needed. */
public final class AiLearningGroupingTests {
    static int checks;
    static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    static Ink.Stroke stroke(float x,float y,float endX,float endY){
        Ink.Stroke s=new Ink.Stroke();s.tool="fountain";s.width=2;
        s.points.add(new Ink.Pt(x,y,.3f,0,0));s.points.add(new Ink.Pt(endX,endY,.7f,0,0));return s;
    }
    static final class RefTile {
        final ArrayList<Ink.Stroke> strokes=new ArrayList<>();
        float l=Float.MAX_VALUE,t=Float.MAX_VALUE,r=-Float.MAX_VALUE,b=-Float.MAX_VALUE;
        void add(Ink.Stroke s){
            float[] x=s.bounds();l=Math.min(l,x[0]);t=Math.min(t,x[1]);r=Math.max(r,x[2]);b=Math.max(b,x[3]);strokes.add(s);
        }
    }
    // Exact baseline grouping/duplicate bounds path reproduced.
    static ArrayList<RefTile> reference(Ink.Page page){
        LinkedHashMap<String,RefTile> result=new LinkedHashMap<>();
        for(Ink.Stroke s:page.strokes)if(AiLearningCore.eligible(page,s)){
            float[] b=s.bounds();if(b[2]-b[0]>AiLearningCore.TILE*1.5f||b[3]-b[1]>AiLearningCore.TILE*1.5f)continue;
            int x=(int)Math.floor(((double)b[0]+b[2])*.5/AiLearningCore.TILE),y=(int)Math.floor(((double)b[1]+b[3])*.5/AiLearningCore.TILE),part=0;
            String key=x+":"+y+":"+part;RefTile tile=result.get(key);
            while(tile!=null&&tile.strokes.size()>=4000){key=x+":"+y+":"+(++part);tile=result.get(key);}
            if(tile==null){tile=new RefTile();result.put(key,tile);}tile.add(s);
        }
        return new ArrayList<>(result.values());
    }
    static void compare(Ink.Page page,String label){
        ArrayList<RefTile> expected=reference(page);
        ArrayList<AiLearningCore.Tile> actual=AiLearningCore.tiles(page);
        check(actual.size()==expected.size(),label+" tile count");
        for(int i=0;i<actual.size();i++){
            RefTile ref=expected.get(i);AiLearningCore.Tile got=actual.get(i);
            check(ref.strokes.equals(got.strokes),label+" exact identity+paint order tile "+i);
            check(got.strokes.size()<=4000,label+" bounded tile "+i);
            check(Float.floatToIntBits(ref.l)==Float.floatToIntBits(got.l)&&
                  Float.floatToIntBits(ref.t)==Float.floatToIntBits(got.t)&&
                  Float.floatToIntBits(ref.r)==Float.floatToIntBits(got.r)&&
                  Float.floatToIntBits(ref.b)==Float.floatToIntBits(got.b),label+" exact bitwise bounds tile "+i);
        }
        // A second pass over the private loaded snapshot is equivalent to reusing it.
        ArrayList<AiLearningCore.Tile> repeated=AiLearningCore.tiles(page);
        check(repeated.size()==actual.size(),label+" deterministic count");
        for(int i=0;i<actual.size();i++)check(repeated.get(i).strokes.equals(actual.get(i).strokes),label+" deterministic order "+i);
    }
    public static void main(String[] args){
        compare(new Ink.Page(),"empty");
        Ink.Page page=new Ink.Page();
        Ink.Layer hidden=new Ink.Layer();hidden.id="hidden";hidden.visible=false;page.layers.add(hidden);
        Ink.Stroke hiddenInk=stroke(1,2,3,4);hiddenInk.layer="hidden";page.strokes.add(hiddenInk);
        Ink.Stroke erased=stroke(1,2,3,4);erased.cuts.add(new Ink.Cut(2,3,2));page.strokes.add(erased);
        Ink.Stroke ai=stroke(1,2,3,4);ai.action="ai:dummy";page.strokes.add(ai);
        Ink.Stroke marker=stroke(1,2,3,4);marker.tool="marker";page.strokes.add(marker);
        page.strokes.add(stroke(-1500,-1200,1500,1200));
        check(AiLearningCore.tiles(page).isEmpty(),"ineligible/long/hidden unchanged");
        Random rng=new Random(2026);
        for(int i=0;i<50000;i++){
            // Densely overlapping handwriting, multiple signed cells and exact 4000 partitions.
            float x=i%7==0?-801-rng.nextFloat()*20:40+rng.nextFloat()*20;
            float y=i%11==0?-801-rng.nextFloat()*20:60+rng.nextFloat()*20;
            page.strokes.add(stroke(x,y,x+12,y+15));
        }
        compare(page,"50k dense signed");
        for(int trial=0;trial<20;trial++){
            Ink.Page random=new Ink.Page();
            for(int i=0;i<512;i++){
                float x=rng.nextInt(16000)-8000,y=rng.nextInt(16000)-8000;
                random.strokes.add(stroke(x,y,x+rng.nextInt(1400),y+rng.nextInt(1400)));
            }
            compare(random,"random "+trial);
        }
        System.out.println("PASS "+checks+" exact grouping count, identity/order, bounds and deterministic reuse checks");
    }
}
