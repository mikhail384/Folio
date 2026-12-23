package ru.folio.notes;

import java.lang.management.ManagementFactory;
import java.lang.reflect.*;
import java.util.*;
import java.security.*;
import org.json.*;

/** Differential test of the actual pure Java geometry, never a device/FPS benchmark. */
public final class HandwritingPerformanceHarness {
    private static volatile long sink;
    private static final Method CURVE;
    private static final Method GAP;
    private static final Constructor<?> WORD;
    static {
        try {
            CURVE=PersonalHandwriting.Model.class.getDeclaredMethod("curve",List.class,PersonalHandwriting.Glyph.class,float.class,float.class,float.class,float.class,float.class);
            CURVE.setAccessible(true);
            Class<?> wordType=Class.forName("ru.folio.notes.PersonalHandwriting$WordRaw");
            WORD=wordType.getDeclaredConstructor(String.class,JSONArray.class);WORD.setAccessible(true);
            GAP=PersonalHandwriting.class.getDeclaredMethod("learnLetterGap",HashMap.class,float.class,List.class);GAP.setAccessible(true);
        } catch(ReflectiveOperationException e){throw new ExceptionInInitializerError(e);}
    }
    static void number(MessageDigest digest,int v){
        digest.update((byte)(v>>>24));digest.update((byte)(v>>>16));digest.update((byte)(v>>>8));digest.update((byte)v);
    }
    static void points(MessageDigest digest,List<Ink.Pt> p){
        number(digest,p.size());for(Ink.Pt q:p)for(float v:new float[]{q.x,q.y,q.p,q.tilt,q.angle,q.azimuth})number(digest,Float.floatToIntBits(v));
    }
    static void text(MessageDigest digest,String value){byte[] b=value.getBytes(java.nio.charset.StandardCharsets.UTF_8);number(digest,b.length);digest.update(b);}
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    static PersonalHandwriting.Glyph fixture(Random r,int size){
        ArrayList<Ink.Stroke> paths=new ArrayList<>();Ink.Stroke stroke=new Ink.Stroke();stroke.tool="fountain";stroke.width=2f;
        for(int i=0;i<size;i++){float x=(float)(Math.sin(i*.8125)*60)+r.nextFloat(),y=(float)(Math.cos(i*.41)*48)+r.nextFloat();float pressure=i%7==0?0:i%5==0?2:r.nextFloat()*2;float tilt=i%9==0?Float.NaN:r.nextFloat()*Math.PI>1.57?1.57f:r.nextFloat()*1.57f;stroke.points.add(new Ink.Pt(x,y,pressure,tilt,r.nextFloat()*15-7.5f,r.nextFloat()*15-7.5f));}
        paths.add(stroke);return new PersonalHandwriting.Glyph('а',paths,10);
    }
    @SuppressWarnings("unchecked")
    static List<Ink.Pt> curve(PersonalHandwriting.Glyph g,float height) throws Exception {
        return (List<Ink.Pt>)CURVE.invoke(null,g.paths.get(0).points,g,-500.3f,812.5f,.842f,.0215f,height);
    }
    static void verify() throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");int cases=0,coords=0;
        Random r=new Random(51133);
        for(int j=0;j<320;j++){PersonalHandwriting.Glyph g=fixture(r,j==0?1:2+r.nextInt(175));for(float height:new float[]{.12f,12,120,500}){List<Ink.Pt> p=curve(g,height);points(d,p);cases++;coords+=6*p.size();}}
        for(ExtendedShapeTests.Fixture f:ExtendedShapeTests.fixtures())for(int v=0;v<12;v++){
            Ink.Stroke input=ExtendedShapeTests.draw(f,v);if(v%4==0)input.tool="marker";
            ShapeRecognizer.Result fit=ShapeRecognizer.recognize(input,1);
            text(d,fit==null?"null":fit.kind);cases++;
            if(fit!=null){points(d,fit.stroke.points);for(float t:new float[]{0,.25f,.75f,1})points(d,fit.frame(t).points);}
        }
        // Direct edge-refinement tests include near ties and exact ties. Original sample order must remain identical.
        for(int j=0;j<120;j++){int n=3+r.nextInt(21);
            List<Ink.Pt> input=ShapeRecognizer.resample(ExtendedShapeTests.regular(n),97);
            ArrayList<Ink.Pt> vertices=new ArrayList<>();
            for(int i=0;i<n;i++)vertices.add(new Ink.Pt((float)(120*Math.cos(i*2*Math.PI/n)),(float)(120*Math.sin(i*2*Math.PI/n)),1,0,0));
            points(d,PolygonFitter.refine(input,vertices,240));cases++;
        }
        // Rotation samples use the same normalized circular interpolation even after wrap,
        // repeated timestamps, invalid sensor samples and a long queued input history.
        RotationHistory history=new RotationHistory();
        long time=1;
        for(int i=0;i<1000;i++){
            int increment=i%11==0?0:1+r.nextInt(20);time+=increment;
            boolean ok=history.add(i%13==0?Float.NaN:r.nextFloat()*720-360,time);
            if(i%13==0&&ok)throw new AssertionError("invalid rotation accepted");
            for(long t=Math.max(0,time-1000);t<=time+10;t+=7){
                float actual=history.at(t,-99),expected=rotationReference(history,t,-99);
                if(Float.floatToIntBits(actual)!=Float.floatToIntBits(expected))throw new AssertionError("rotation interpolation changed");
                number(d,Float.floatToIntBits(actual));cases++;
            }
        }
        // Repeat calibration using actual serialized in-memory stroke model; no filesystem or real personal samples.
        Object[] calibration=calibration(r);
        Object result=GAP.invoke(null,calibration);
        Field gap=result.getClass().getDeclaredField("gap"),examples=result.getClass().getDeclaredField("examples");gap.setAccessible(true);examples.setAccessible(true);
        number(d,Float.floatToIntBits(gap.getFloat(result)));number(d,examples.getInt(result));
        System.out.println("DIFF cases="+cases+" curve-float-values="+coords+" calibration-accepted="+examples.getInt(result)+" sha256="+hex(d.digest()));
    }
    static float rotationReference(RotationHistory history,long time,float fallback){
        if(history.count==0)return fallback;
        int latest=(history.start+history.count-1)%RotationHistory.CAPACITY;
        if(time>=history.times[latest])return history.angles[latest];
        if(time<=history.times[history.start])return history.angles[history.start];
        for(int n=history.count-2;n>=0;n--){int left=(history.start+n)%RotationHistory.CAPACITY,right=(left+1)%RotationHistory.CAPACITY;
            if(history.times[left]<=time){float f=(time-history.times[left])/(float)(history.times[right]-history.times[left]);return history.angles[left]+InkGeometry.delta(history.angles[left],history.angles[right])*f;}
        }
        return fallback;
    }
    static Object[] calibration(Random r) throws Exception {
        HashMap<Integer,ArrayList<PersonalHandwriting.Glyph>> map=new HashMap<>();
        List<Object> words=new ArrayList<>();
        for(char c='a';c<='h';c++){ArrayList<PersonalHandwriting.Glyph> variants=new ArrayList<>();for(int i=0;i<180;i++){Ink.Stroke st=new Ink.Stroke();st.points.add(new Ink.Pt(0,0,.4f,0,0));st.points.add(new Ink.Pt(10+r.nextFloat()*2,22,.55f,0,0));ArrayList<Ink.Stroke> paths=new ArrayList<>();paths.add(st);variants.add(new PersonalHandwriting.Glyph(c,paths,22));}map.put((int)c,variants);}
        // 900 synthetic examples with width compatible with a word of 16 glyphs.
        for(int i=0;i<900;i++){Ink.Stroke st=new Ink.Stroke();st.points.add(new Ink.Pt(0,0,.4f,0,0));st.points.add(new Ink.Pt(190+r.nextFloat()*20,22,.55f,0,0));words.add(WORD.newInstance("abcdefgabhfghabc",new JSONArray().put(st.json())));}
        return new Object[]{map,22f,words};
    }
    interface Task {void run()throws Exception;}
    static void bench(String name,Task task,int reps)throws Exception{
        com.sun.management.ThreadMXBean bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        boolean mem=bean.isThreadAllocatedMemorySupported();if(mem&&!bean.isThreadAllocatedMemoryEnabled())bean.setThreadAllocatedMemoryEnabled(true);
        for(int i=0;i<4;i++)task.run();
        long[] times=new long[reps],bytes=new long[reps];long thread=Thread.currentThread().getId();
        for(int i=0;i<reps;i++){long before=mem?bean.getThreadAllocatedBytes(thread):-1,start=System.nanoTime();task.run();times[i]=System.nanoTime()-start;bytes[i]=mem?bean.getThreadAllocatedBytes(thread)-before:-1;}
        Arrays.sort(times);Arrays.sort(bytes);System.out.printf(Locale.ROOT,"BENCH %s median_ms=%.3f median_alloc_bytes=%d reps=%d%n",name,times[reps/2]/1e6,bytes[reps/2],reps);
    }
    static void benchmark()throws Exception{
        PersonalHandwriting.Glyph[] many=new PersonalHandwriting.Glyph[48];Random r=new Random(8192);for(int i=0;i<many.length;i++)many[i]=fixture(r,120+i);
        bench("curve_1500_dense_paths",()->{long n=0;for(int j=0;j<1500;j++)n+=curve(many[j%many.length],12).size();sink=n;},5);
        Object[] calibration=calibration(r);
        bench("calibration_900_words_180_variants",()->{for(int j=0;j<4;j++)sink+=GAP.invoke(null,calibration).hashCode();},5);
        List<Ink.Stroke> inputs=new ArrayList<>();for(ExtendedShapeTests.Fixture f:ExtendedShapeTests.fixtures())for(int j=0;j<4;j++)inputs.add(ExtendedShapeTests.draw(f,j));
        bench("recognize_96_varied_contours",()->{long n=0;for(Ink.Stroke input:inputs){ShapeRecognizer.Result fit=ShapeRecognizer.recognize(input,1);if(fit!=null)n+=fit.stroke.points.size();}sink=n;},7);
        RotationHistory history=new RotationHistory();for(int i=0;i<96;i++)history.add((i*15)%360,i*10);
        long[] times=new long[250_000];for(int i=0;i<times.length;i++)times[i]=320+r.nextInt(640);
        bench("rotation_250k_delayed_samples",()->{float sum=0;for(long t:times)sum+=history.at(t,0);sink=Float.floatToIntBits(sum);},7);
    }
    public static void main(String[] args)throws Exception{verify();if(args.length>0&&args[0].equals("bench"))benchmark();}
}
