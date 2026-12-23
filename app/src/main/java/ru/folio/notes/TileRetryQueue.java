package ru.folio.notes;

import java.util.*;

/** Main-thread-only retry deadlines: at most one scheduled wake per tile cache. */
final class TileRetryQueue<K> {
    static final long DELAY_MS=2000,MIN_WAKE_SPACING_MS=16;
    interface Clock {long now();}
    interface Scheduler {boolean postAt(Runnable task,long deadline);void remove(Runnable task);}
    private final Clock clock;
    private final Scheduler scheduler;
    private final HashMap<K,Long> deadlines=new HashMap<>();
    // CanvasTiles supplies a newly built, immutable-for-this-frame visible set.
    private Set<K> visible=Collections.emptySet();
    private Runnable invalidate,armedTask;
    private long armedAt=Long.MAX_VALUE,generation,lastWakeAt=Long.MIN_VALUE;
    TileRetryQueue(Clock clock,Scheduler scheduler){this.clock=clock;this.scheduler=scheduler;}
    void visible(Set<K> keys,Runnable invalidate){this.visible=keys;this.invalidate=invalidate;deadlines.keySet().removeIf(key->!keys.contains(key));arm();}
    void failed(K key){if(!visible.contains(key))return;long now=clock.now();deadlines.put(key,now>Long.MAX_VALUE-DELAY_MS?Long.MAX_VALUE:now+DELAY_MS);arm();}
    boolean waiting(K key){Long due=deadlines.get(key);if(due==null)return false;if(clock.now()<due)return true;deadlines.remove(key);arm();return false;}
    void succeeded(K key){if(deadlines.remove(key)!=null)arm();}
    void clear(){deadlines.clear();visible=Collections.emptySet();invalidate=null;lastWakeAt=Long.MIN_VALUE;cancelTimer();}
    private void cancelTimer(){if(armedTask!=null)scheduler.remove(armedTask);armedTask=null;armedAt=Long.MAX_VALUE;generation++;}
    private void arm(){
        long earliest=Long.MAX_VALUE;for(long when:deadlines.values())earliest=Math.min(earliest,when);
        // Nearby per-tile deadlines are grouped at frame cadence rather than
        // issuing a burst of one invalidation per failed tile. Never retry early.
        if(earliest!=Long.MAX_VALUE&&lastWakeAt!=Long.MIN_VALUE)earliest=Math.max(earliest,lastWakeAt>Long.MAX_VALUE-MIN_WAKE_SPACING_MS?Long.MAX_VALUE:lastWakeAt+MIN_WAKE_SPACING_MS);
        if(armedTask!=null&&earliest==armedAt)return;
        if(armedTask!=null)cancelTimer();
        if(earliest==Long.MAX_VALUE||invalidate==null)return;
        long token=++generation;Runnable task=()->wake(token);armedAt=earliest;armedTask=task;
        if(!scheduler.postAt(task,earliest)){armedTask=null;armedAt=Long.MAX_VALUE;generation++;}
    }
    private void wake(long token){
        if(token!=generation||armedTask==null)return;armedTask=null;armedAt=Long.MAX_VALUE;
        boolean due=false;long now=clock.now();Iterator<Map.Entry<K,Long>> it=deadlines.entrySet().iterator();
        while(it.hasNext()){Map.Entry<K,Long> next=it.next();if(!visible.contains(next.getKey()))it.remove();else if(next.getValue()<=now){it.remove();due=true;}}
        Runnable redraw=invalidate;if(due&&redraw!=null)lastWakeAt=now;arm();if(due&&redraw!=null)redraw.run();
    }
}
