package ru.folio.notes;

import java.util.Random;

/** Desktop-only parity checks for the exact animation geometry and chrome change detector. */
public final class ChromePerformanceTests {
    static int checks;
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
    static boolean same(float a,float b){return Float.floatToIntBits(a)==Float.floatToIntBits(b);}
    static void angles(){
        for(int count=-1;count<25;count++)for(int i=-2;i<27;i++)for(float radius:new float[]{0,-0f,0.01f,32,78,115,1234567.89f,Float.NaN}){
            double angle=(i*360f/Math.max(1,count)-90)*Math.PI/180;
            check(same(RadialPalette.x(i,radius,count),(float)Math.cos(angle)*radius),"x parity");
            check(same(RadialPalette.y(i,radius,count),(float)Math.sin(angle)*radius),"y parity");
        }
    }
    static class ReferenceSpring{
        float value,target,velocity;final float frequency;
        ReferenceSpring(float value,float frequency){this.value=target=value;this.frequency=frequency;}
        boolean step(float seconds){
            float dt=Float.isFinite(seconds)?Math.max(0,Math.min(1,seconds)):0,d=value-target,a=velocity+frequency*d,e=(float)Math.exp(-frequency*dt);
            value=target+(d+a*dt)*e;velocity=(velocity-frequency*a*dt)*e;
            if(Math.abs(value-target)<.0005f&&Math.abs(velocity)<.008f){value=target;velocity=0;return false;}return true;
        }
    }
    static void springs(){
        Random r=new Random(49835);
        for(float frequency:new float[]{0,22,23,24,28,30,-100,Float.NaN})for(int run=0;run<120;run++){
            float start=run%2==0?0:1;SmoothSpring candidate=new SmoothSpring(start,frequency);ReferenceSpring reference=new ReferenceSpring(start,frequency);
            for(int frame=0;frame<100;frame++){
                if(frame%41==0){float target=r.nextInt(5)-2;candidate.target(target);reference.target=target;}
                float dt=frame%11==0?Float.NaN:frame%3==0?1f/60:1f/120;
                check(candidate.step(dt)==reference.step(dt),"settle flag");
                check(same(candidate.value,reference.value)&&same(candidate.velocity,reference.velocity),"spring parity");
            }
        }
        SmoothSpring frozen=new SmoothSpring(-0f,28);frozen.target(+0f);check(!frozen.step(1f/120)&&same(frozen.value,+0f),"signed zero snap");
    }
    static void chrome(){
        ChromeVisualState[] tiles=new ChromeVisualState[12];for(int i=0;i<tiles.length;i++)tiles[i]=new ChromeVisualState();
        int calls=0;
        for(int frame=0;frame<100000;frame++){
            int color=frame<50000?0xff112233:0xff334455;
            for(int i=0;i<tiles.length;i++){
                // Only one tool's color changes; slider-width changes do not affect the tiles.
                if(tiles[i].update(i==3?color:0xff998877,false,false,i==4?new String("area"):null))calls++;
            }
        }
        check(calls==13,"12 initial draws + one changed tile across 1.2m refresh checks");
        ChromeVisualState dot=new ChromeVisualState();
        for(boolean enabled:new boolean[]{false,true})for(boolean selected:new boolean[]{false,true}){
            check(dot.update(123,enabled,selected,"area"),"each state change applied");
            check(!dot.update(123,enabled,selected,new String("area")),"identical content ignored");
        }
        check(dot.update(123,true,true,"stroke"),"eraser mode updates");
        check(!dot.update(123,true,true,"stroke"),"same eraser mode");
        check(dot.update(0,true,true,null),"switch variants");
    }
    public static void main(String[] args){angles();springs();chrome();System.out.println("PASS "+checks+" exact geometry, spring and chrome-state assertions");}
}
