package ru.folio.notes;

import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import java.util.*;

/** Parse only a complete private APK and use platform-verified signing details. */
final class FolioUpdateArchive {
    static long code(PackageInfo info){return Build.VERSION.SDK_INT>=28?info.getLongVersionCode():info.versionCode;}
    static PackageInfo installed(Context context)throws PackageManager.NameNotFoundException{
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        return context.getPackageManager().getPackageInfo(context.getPackageName(),flags);
    }
    static long verify(Context context,File file,FolioUpdateRelease release)throws Exception{
        if(file==null||!file.isFile())throw new IOException("APK недоступен");
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo old=installed(context);
        PackageInfo candidate=context.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(),flags);
        if(candidate==null||!FolioUpdatePolicy.PACKAGE.equals(old.packageName))throw new IOException("Не удалось проверить APK");
        FolioUpdatePolicy.validateArchive(candidate.packageName,code(old),code(candidate),candidate.versionName,release.version);
        boolean accepted;
        if(Build.VERSION.SDK_INT>=28){
            SigningInfo a=old.signingInfo,b=candidate.signingInfo;
            if(a==null||b==null)throw new IOException("APK не содержит проверяемую подпись");
            accepted=FolioUpdatePolicy.signers(hashes(a.getApkContentsSigners()),hashes(b.getApkContentsSigners()),
                    a.hasMultipleSigners()?null:hashes(a.getSigningCertificateHistory()),
                    b.hasMultipleSigners()?null:hashes(b.getSigningCertificateHistory()),true);
        }else accepted=FolioUpdatePolicy.signers(hashes(old.signatures),hashes(candidate.signatures),null,null,false);
        if(!accepted)throw new IOException("Подпись APK несовместима с установленным Folio");
        return code(candidate);
    }
    private static List<String> hashes(Signature[] value)throws Exception{
        if(value==null||value.length==0)return null;
        ArrayList<String> result=new ArrayList<>(value.length);
        for(Signature cert:value){if(cert==null)return null;result.add(FolioUpdatePolicy.sha256(cert.toByteArray()));}
        return result;
    }
}
