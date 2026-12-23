package ru.folio.notes;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import java.io.IOException;
import java.util.*;

/** Resolve a system installer, not an arbitrary viewer or resolver/chooser. No launch here. */
final class FolioUpdateInstaller {
    private static final int FLAGS=PackageManager.MATCH_DEFAULT_ONLY|PackageManager.MATCH_SYSTEM_ONLY;
    private static boolean system(ResolveInfo info){return info!=null&&info.activityInfo!=null&&info.activityInfo.applicationInfo!=null&&
            (info.activityInfo.applicationInfo.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;}
    private static ResolveInfo choose(PackageManager pm,Intent request,Set<String> requiredPackages){
        ArrayList<ResolveInfo> candidates=new ArrayList<>();
        for(ResolveInfo found:pm.queryIntentActivities(request,FLAGS))if(system(found)&&(requiredPackages==null||requiredPackages.contains(found.activityInfo.packageName)))candidates.add(found);
        ResolveInfo resolved=pm.resolveActivity(request,FLAGS);
        if(system(resolved))for(ResolveInfo found:candidates)if(resolved.activityInfo.packageName.equals(found.activityInfo.packageName)&&resolved.activityInfo.name.equals(found.activityInfo.name))return found;
        return candidates.size()==1?candidates.get(0):null;
    }
    static Intent resolve(PackageManager pm,Uri uri)throws IOException{
        Intent install=new Intent(Intent.ACTION_INSTALL_PACKAGE).setData(uri);
        ResolveInfo chosen=choose(pm,install,null);
        if(chosen==null){
            // Some OEMs resolve content:// MIME automatically for INSTALL_PACKAGE.
            // Find actual system INSTALL_PACKAGE handlers without a resolved MIME,
            // then allow ACTION_VIEW only in those same packages.
            Intent typeLess=new Intent(Intent.ACTION_INSTALL_PACKAGE).setData(Uri.parse("content://"+FolioUpdateProvider.AUTHORITY+"/apk/nonexistent"));
            HashSet<String> installerPackages=new HashSet<>();
            for(ResolveInfo found:pm.queryIntentActivities(typeLess,FLAGS))if(system(found))installerPackages.add(found.activityInfo.packageName);
            if(!installerPackages.isEmpty()){
                Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,FolioUpdateProvider.MIME);
                chosen=choose(pm,view,installerPackages);if(chosen!=null)install=view;
            }
        }
        if(chosen==null)throw new IOException("Системный установщик APK недоступен");
        install.setClassName(chosen.activityInfo.packageName,chosen.activityInfo.name);
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.setClipData(ClipData.newRawUri("Folio.apk",uri));
        return install;
    }
}
