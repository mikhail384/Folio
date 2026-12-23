package ru.folio.notes;

import java.util.*;

/** Immutable segment blocks shared by hit testing and visible geometry preparation. */
final class StrokeChunks {
    static final int BLOCK=96;
    static final ThreadLocal<MarkerMeshes> MARKERS=ThreadLocal.withInitial(MarkerMeshes::new);
    /** Cached exact polygons, shared across mask replacements, with an 8 MiB ceiling. */
    static final class MarkerMeshes {
        static final int MAX_FLOATS=2*1024*1024,MAX_MESHES=2048;
        final LinkedHashMap<Chunk,MarkerMesh> meshes=new LinkedHashMap<>(64,.75f,true);
        int floats,builds;
        MarkerMesh get(Ink.Stroke stroke,Chunk chunk){
            MarkerMesh mesh=meshes.get(chunk);if(mesh!=null)return mesh;
            mesh=new MarkerMesh(chunk.fragment(stroke));builds++;meshes.put(chunk,mesh);floats+=mesh.data.length;
            Iterator<Map.Entry<Chunk,MarkerMesh>> it=meshes.entrySet().iterator();
            while((floats>MAX_FLOATS||meshes.size()>MAX_MESHES)&&meshes.size()>1){floats-=it.next().getValue().data.length;it.remove();}
            return mesh;
        }
        void clear(){meshes.clear();floats=builds=0;}
    }
    static final class MarkerMesh {
        final float[] data;
        MarkerMesh(Ink.Stroke stroke){
            class Builder implements InkGeometry.Sink {
                float[] values=new float[512];int count;
                public void ellipse(float x,float y,float rx,float ry,float angle){}
                public void quad(float ax,float ay,float bx,float by,float cx,float cy,float dx,float dy){
                    if(count+12>values.length)values=Arrays.copyOf(values,values.length*2);
                    values[count++]=Math.min(Math.min(ax,bx),Math.min(cx,dx));values[count++]=Math.min(Math.min(ay,by),Math.min(cy,dy));
                    values[count++]=Math.max(Math.max(ax,bx),Math.max(cx,dx));values[count++]=Math.max(Math.max(ay,by),Math.max(cy,dy));
                    values[count++]=ax;values[count++]=ay;values[count++]=bx;values[count++]=by;
                    values[count++]=cx;values[count++]=cy;values[count++]=dx;values[count++]=dy;
                }
            }
            Builder builder=new Builder();InkGeometry.sweep(stroke,builder);data=Arrays.copyOf(builder.values,builder.count);
        }
        static boolean inside(float[] data,int offset,float x,float y){
            boolean positive=false,negative=false;float area=0,ax=data[offset],ay=data[offset+1];
            for(int i=0;i<4;i++){int a=offset+i*2,b=offset+((i+1)&3)*2;
                float cross=(data[b]-data[a])*(y-data[a+1])-(data[b+1]-data[a+1])*(x-data[a]);
                positive|=cross>1e-5;negative|=cross<-1e-5;
                area+=(data[a]-ax)*(data[b+1]-ay)-(data[a+1]-ay)*(data[b]-ax);
            }return Math.abs(area)>1e-5&&!(positive&&negative);
        }
        static boolean sweepQuad(float[] data,int offset,float x,float y,float z,float w,float radius,float l,float t,float r,float bottom){
            if(data[offset]>r||data[offset+2]<l||data[offset+1]>bottom||data[offset+3]<t)return false;
            int first=offset+4;
            for(int i=0;i<4;i++){int a=first+i*2,b=first+((i+1)&3)*2;
                if(Ink.segmentsDistance(x,y,z,w,data[a],data[a+1],data[b],data[b+1])<=radius)return true;}
            return inside(data,first,x,y)||inside(data,first,z,w);
        }
        boolean sweep(float x,float y,float z,float w,float radius){
            float l=Math.min(x,z)-radius,t=Math.min(y,w)-radius,r=Math.max(x,z)+radius,bottom=Math.max(y,w)+radius;
            for(int offset=0;offset<data.length;offset+=12)if(sweepQuad(data,offset,x,y,z,w,radius,l,t,r,bottom))return true;
            return false;
        }
        // For exceptionally dense passes, the working set is much larger than the
        // cache. Stream precisely the same hulls until the first hit; do not build
        // and immediately evict thousands of complete meshes on the UI thread.
        static boolean stream(Ink.Stroke stroke,float x,float y,float z,float w,float radius){
            float l=Math.min(x,z)-radius,t=Math.min(y,w)-radius,r=Math.max(x,z)+radius,bottom=Math.max(y,w)+radius;
            final boolean[] hit={false};final float[] quad=new float[12];
            InkGeometry.markerSweep(stroke,new InkGeometry.Sink(){
                public void ellipse(float px,float py,float rx,float ry,float theta){}
                public void quad(float ax,float ay,float bx,float by,float cx,float cy,float dx,float dy){
                    if(hit[0])return;
                    quad[0]=Math.min(Math.min(ax,bx),Math.min(cx,dx));quad[1]=Math.min(Math.min(ay,by),Math.min(cy,dy));
                    quad[2]=Math.max(Math.max(ax,bx),Math.max(cx,dx));quad[3]=Math.max(Math.max(ay,by),Math.max(cy,dy));
                    quad[4]=ax;quad[5]=ay;quad[6]=bx;quad[7]=by;quad[8]=cx;quad[9]=cy;quad[10]=dx;quad[11]=dy;
                    hit[0]=sweepQuad(quad,0,x,y,z,w,radius,l,t,r,bottom);
                }
            },hit);
            return hit[0];
        }
    }
    static final class Chunk {
        final int from,to;final float[] bounds;Ink.Stroke fragment;
        Chunk(Ink.Stroke s,int from,int to){this.from=from;this.to=to;float l=Float.MAX_VALUE,t=l,r=-l,b=-l;for(int i=from;i<to;i++){Ink.Pt p=s.points.get(i);l=Math.min(l,p.x);t=Math.min(t,p.y);r=Math.max(r,p.x);b=Math.max(b,p.y);}bounds=new float[]{l-s.width,t-s.width,r+s.width,b+s.width};}
        Ink.Stroke fragment(Ink.Stroke s){if(from==0&&to==s.points.size())return s;if(fragment==null){fragment=new Ink.Stroke();fragment.tool=s.tool;fragment.width=s.width;fragment.color=s.color;fragment.points.addAll(s.points.subList(s.tool.equals("tape")?Math.max(0,from-1):from,to));}return fragment;}
    }
    final float[] bounds;final ArrayList<Chunk> chunks=new ArrayList<>();final int count;final Ink.Pt first,last;final String tool;final float width;
    StrokeChunks(Ink.Stroke s){count=s.points.size();first=count==0?null:s.points.get(0);last=count==0?null:s.points.get(count-1);tool=s.tool;width=s.width;for(int i=0;i<count;i+=BLOCK)chunks.add(new Chunk(s,Math.max(0,i-1),Math.min(count,i+BLOCK)));if(s.tool.equals("text")||count==0)bounds=s.bounds();else {float l=Float.MAX_VALUE,t=l,r=-l,b=-l;for(Chunk c:chunks){l=Math.min(l,c.bounds[0]);t=Math.min(t,c.bounds[1]);r=Math.max(r,c.bounds[2]);b=Math.max(b,c.bounds[3]);}bounds=new float[]{l,t,r,b};}}
    boolean matches(Ink.Stroke s){int n=s.points.size();return n==count&&width==s.width&&tool.equals(s.tool)&&(n==0||s.points.get(0)==first&&s.points.get(n-1)==last);}
    static long[] shapeSampleRange(float x,float y,float z,float w,float radius,float[] bounds,int n){
        double lo=0,hi=1;float[] start={x,y},end={z,w};
        for(int axis=0;axis<2;axis++){
            float a=start[axis],b=end[axis],delta=b-a;
            if(!Float.isFinite(a)||!Float.isFinite(b)||!Float.isFinite(delta))return new long[]{1,0};
            // The old interpolator evaluates in float, so enlarge the clipping
            // bounds for floating-point roundoff, especially at far world coords.
            double pad=radius+8.0*((double)Math.ulp(a)+Math.ulp(b)+Math.ulp(delta));
            double left=(double)bounds[axis]-pad,right=(double)bounds[axis+2]+pad;
            if(delta==0){if(a<left||a>right)return new long[]{1,0};continue;}
            double from=(left-a)/delta,to=(right-a)/delta;
            lo=Math.max(lo,Math.min(from,to));hi=Math.min(hi,Math.max(from,to));if(lo>hi)return new long[]{1,0};
        }
        return new long[]{Math.max(0,(long)Math.floor(lo*n)-2),Math.min((long)n,(long)Math.ceil(hi*n)+2)};
    }
    /** A rectangle outline cannot be hit by a sweep wholly inside its inset
     * rectangle. The convex inset contains every interpolated sample; include a
     * conservative float roundoff allowance for the legacy point/segment math. */
    private static boolean rectInteriorMiss(Ink.Stroke stroke,float x,float y,float z,float w,float radius){
        if(stroke.points.size()<2)return false;Ink.Pt first=stroke.points.get(0),last=stroke.points.get(stroke.points.size()-1);
        double left=Math.min(first.x,last.x),right=Math.max(first.x,last.x),top=Math.min(first.y,last.y),bottom=Math.max(first.y,last.y);
        double hit=radius+stroke.width*.6f;
        double dx=8.0*((double)Math.ulp(x)+Math.ulp(z)+Math.ulp(z-x)+Math.ulp(first.x)+Math.ulp(last.x)+Math.ulp(last.x-first.x));
        double dy=8.0*((double)Math.ulp(y)+Math.ulp(w)+Math.ulp(w-y)+Math.ulp(first.y)+Math.ulp(last.y)+Math.ulp(last.y-first.y));
        return Math.min(x,z)>left+hit+dx&&Math.max(x,z)<right-hit-dx&&Math.min(y,w)>top+hit+dy&&Math.max(y,w)<bottom-hit-dy;
    }
    boolean hit(Ink.Stroke s,float x,float y,float radius){return !s.covered(x,y,radius)&&sweep(s,x,y,x,y,radius);}
    boolean sweep(Ink.Stroke s,float x,float y,float z,float w,float radius){return sweep(s,x,y,z,w,radius,true);}
    boolean sweep(Ink.Stroke s,float x,float y,float z,float w,float radius,boolean cacheMisses){
        float l=Math.min(x,z)-radius,t=Math.min(y,w)-radius,r=Math.max(x,z)+radius,b=Math.max(y,w)+radius;
        if(!CanvasViewport.overlaps(bounds,l,t,r,b))return false;
        if(s.tool.equals("text"))return true;
        if(s.tool.equals("rect")||s.tool.equals("ellipse")){
            if(s.tool.equals("rect")&&rectInteriorMiss(s,x,y,z,w,radius))return false;
            int n=Math.max(1,(int)Math.ceil(Ink.dist(x,y,z,w)/Math.max(2,radius/2)));
            long[] range=shapeSampleRange(x,y,z,w,radius,bounds,n);
            // Same original sample positions, just skip positions whose centers
            // provably cannot reach this shape. A long counter cannot overflow
            // at Integer.MAX_VALUE when an extremely zoomed-out sweep is sampled.
            boolean wide=n>1_000_000;for(long i=range[0];i<=range[1];i++){
                // Float interpolation loses many world units on a billion-sample
                // sweep. Use double only in this extreme range; ordinary input
                // retains exactly the old sample arithmetic.
                float px=wide?(float)(x+((double)z-x)*i/n):x+(z-x)*i/n;
                float py=wide?(float)(y+((double)w-y)*i/n):y+(w-y)*i/n;
                if(s.hit(px,py,radius))return true;
            }return false;
        }
        float distance=radius+width*(tool.equals("brush")?.9f:.6f);
        for(Chunk chunk:chunks){if(!CanvasViewport.overlaps(chunk.bounds,l,t,r,b))continue;
            if(tool.equals("marker")){
                MarkerMeshes cache=MARKERS.get();MarkerMesh mesh=cacheMisses?cache.get(s,chunk):cache.meshes.get(chunk);
                if(mesh!=null?mesh.sweep(x,y,z,w,radius):MarkerMesh.stream(chunk.fragment(s),x,y,z,w,radius))return true;continue;
            }
            if(chunk.to-chunk.from==1){Ink.Pt p=s.points.get(chunk.from);if(Ink.segment(p.x,p.y,x,y,z,w)<distance)return true;}
            for(int i=chunk.from+1;i<chunk.to;i++){Ink.Pt a=s.points.get(i-1),end=s.points.get(i);if(Ink.segmentsDistance(x,y,z,w,a.x,a.y,end.x,end.y)<distance)return true;}
        }return false;
    }

}
