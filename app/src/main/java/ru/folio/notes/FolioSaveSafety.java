package ru.folio.notes;

import java.util.*;

/** Tracks every admitted document write and failed snapshot until a newer full save succeeds.
 * Unknown allocation failures fail closed. Shared across store instances in one process. */
final class FolioSaveSafety {
    private final HashMap<String,Long> latest=new HashMap<>();
    private final HashMap<String,Integer> counts=new HashMap<>();
    private final HashSet<String> failed=new HashSet<>();
    private long serial;
    private int pending;
    private boolean uncertain;
    synchronized long begin(String id){
        long ticket=++serial;
        try{
            latest.put(id,ticket);counts.put(id,counts.getOrDefault(id,0)+1);pending++;
            return ticket;
        }catch(OutOfMemoryError error){uncertain=true;return -1;}
    }
    synchronized void failedSnapshot(String id){
        try{latest.put(id,++serial);failed.add(id);}
        catch(OutOfMemoryError error){uncertain=true;}
    }
    synchronized void finish(String id,long ticket,boolean success){
        if(ticket<0){uncertain=true;return;}
        try{
            Integer count=counts.get(id);if(count==null||count<1||pending<1){uncertain=true;return;}
            pending--;if(count==1)counts.remove(id);else counts.put(id,count-1);
            if(Objects.equals(latest.get(id),ticket)){
                if(success)failed.remove(id);else failed.add(id);
            }
            // Across two store instances, an older queued write could complete last.
            // Conservatively require a fresh successful save in that case.
            if(!counts.containsKey(id)&&!Objects.equals(latest.get(id),ticket))failed.add(id);
            if(!counts.containsKey(id)&&!failed.contains(id))latest.remove(id);
        }catch(OutOfMemoryError error){uncertain=true;}
    }
    synchronized boolean safe(){return !uncertain&&pending==0&&failed.isEmpty();}
}
