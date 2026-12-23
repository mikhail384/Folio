package ru.folio.notes;

import java.util.Arrays;

/** Same source runs against baseline and candidate. Not a device-FPS benchmark. */
public final class AnimationMicrobench {
    static volatile float sink;
    static long radial(int frames){
        float sum=0;long start=System.nanoTime();
        for(int frame=0;frame<frames;frame++){
            int count=8+(frame%5);float radius=78+(frame%120)*.031f;
            for(int i=0;i<count;i++)sum+=RadialPalette.x(i,radius,count)+RadialPalette.y(i,radius,count);
            for(int i=0;i<8;i++)sum+=RadialPalette.x(i,32)+RadialPalette.y(i,32);
        }
        sink=sum;return System.nanoTime()-start;
    }
    static long springs(int frames){
        SmoothSpring[] springs=RadialPalette.highlights();long start=System.nanoTime();float sum=0;
        for(int frame=0;frame<frames;frame++){
            if(frame%360==0){for(int i=0;i<springs.length;i++)springs[i].target(i==frame/360%springs.length?1:0);}
            for(SmoothSpring spring:springs){spring.step(1f/120);sum+=spring.value;}
        }
        sink=sum;return System.nanoTime()-start;
    }
    static void report(String name,boolean ring){
        int frames=160000;for(int warm=0;warm<5;warm++){if(ring)radial(frames);else springs(frames);}
        long[] times=new long[11];
        for(int i=0;i<times.length;i++)times[i]=ring?radial(frames):springs(frames);
        Arrays.sort(times);System.out.println(name+" "+frames+" frames median_ms="+times[times.length/2]/1e6+" p90_ms="+times[9]/1e6);
    }
    public static void main(String[] args){report("radial",true);report("springs",false);}
}
