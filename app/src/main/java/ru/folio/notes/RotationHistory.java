package ru.folio.notes;

/** Small timestamped sensor history; historical pen samples keep their own barrel angle. */
final class RotationHistory {
    static final int CAPACITY=64;
    final long[] times=new long[CAPACITY];final float[] angles=new float[CAPACITY];int start,count;
    void clear(){start=count=0;}
    boolean add(float degrees,long time){
        if(!Float.isFinite(degrees)||degrees<-360||degrees>360||time<0)return false;
        int last=(start+count-1)%CAPACITY;
        if(count>0&&time<times[last])return false;
        float angle=(float)Math.toRadians((degrees%360+360)%360);
        if(count>0&&time==times[last]){angles[last]=angle;return true;}
        int at=(start+count)%CAPACITY;if(count==CAPACITY){at=start;start=(start+1)%CAPACITY;}else count++;
        times[at]=time;angles[at]=angle;return true;
    }
    float at(long time,float fallback){
        if(count==0)return fallback;
        int latest=(start+count-1)%CAPACITY;
        if(time>=times[latest])return angles[latest];
        if(time<=times[start])return angles[start];
        // Typical input uses the latest pair; delayed batches may address any
        // historical sample. Search logical ring indices without scanning 64 entries.
        int lastLeft=(start+count-2)%CAPACITY;
        if(time>=times[lastLeft])return interpolate(lastLeft,latest,time);
        int low=0,high=count-2;
        while(high-low>1){int mid=(low+high)>>>1;if(times[(start+mid)%CAPACITY]<=time)low=mid;else high=mid;}
        return interpolate((start+low)%CAPACITY,(start+high)%CAPACITY,time);
    }
    private float interpolate(int left,int right,long time){
        float t=(time-times[left])/(float)(times[right]-times[left]);
        return angles[left]+InkGeometry.delta(angles[left],angles[right])*t;
    }
}
