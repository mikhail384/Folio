package ru.folio.notes;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** Native Android JSON, package archive parsing and private provider checks.
 * No external network or actual installation. */
public final class FolioUpdateDeviceTests extends Instrumentation{
    int checks;Bundle arguments;
    void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    interface Checked{void run()throws Exception;}
    void reject(Checked work,String label){checks++;try{work.run();}catch(Exception good){return;}throw new AssertionError("Accepted: "+label);}
    JSONObject asset(String tag,String name,long size,String hash)throws Exception{
        JSONObject result=new JSONObject().put("name",name).put("size",size).put("state","uploaded")
                .put("browser_download_url",FolioUpdatePolicy.assetUri(tag,name).toString());
        if(hash!=null)result.put("digest","sha256:"+hash);return result;
    }
    JSONObject release(String tag,boolean draft,boolean preview,JSONArray assets)throws Exception{
        return new JSONObject().put("tag_name",tag).put("draft",draft).put("prerelease",preview).put("assets",assets).put("body","Синтетический список изменений");
    }
    JSONObject release(String tag,boolean draft,boolean preview)throws Exception{
        String name=FolioUpdatePolicy.apkName(FolioUpdatePolicy.Version.parse(tag));String hash=FolioUpdatePolicy.sha256(new byte[]{1,2});
        return release(tag,draft,preview,new JSONArray().put(asset(tag,name,2048,hash)).put(asset(tag,name+".sha256",95,null)));
    }
    static final String[] FIXTURE_NAMES={"valid.apk","wrong-signer.apk","wrong-package.apk","downgrade.apk","wrong-tag.apk","tampered.apk","unsigned.apk"};
    static void cleanFixtures(File directory){
        if(directory==null)return;
        for(String name:FIXTURE_NAMES)new File(directory,name).delete();
        directory.delete();
    }
    static File embeddedFixtures(Context context)throws Exception{
        // All seven APKs and their checksums live only in the opt-in embedded QA asset set.
        // Use internal cache: external app files may be unavailable on QA emulators.
        String assetPath="qa/update-fixtures/";
        Properties hashes=new Properties();
        try(InputStream manifest=context.getAssets().open(assetPath+"sha256.properties")){hashes.load(manifest);}
        if(hashes.size()!=FIXTURE_NAMES.length)throw new IOException("Unexpected updater fixture manifest");
        File directory=new File(context.getCacheDir(),"qa-update-fixtures-"+UUID.randomUUID());
        if(!directory.mkdir())throw new IOException("Cannot create isolated internal fixture cache");
        boolean ok=false;
        try{
            for(String name:FIXTURE_NAMES){
                String sha=hashes.getProperty(name);
                if(sha==null||!sha.matches("[0-9a-f]{64}"))throw new IOException("Missing fixture checksum");
                File target=new File(directory,name);
                try(InputStream input=context.getAssets().open(assetPath+name);OutputStream output=new FileOutputStream(target)){
                    FolioUpdatePolicy.copy(input,output,-1,128*1024L,sha,new FolioUpdatePolicy.Cancel(),null,System.nanoTime()+10_000_000_000L);
                }
            }
            ok=true;return directory;
        }finally{if(!ok)cleanFixtures(directory);}
    }
    @Override public void onCreate(Bundle b){super.onCreate(b);arguments=b;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();boolean passed=false;
        try{
            Context context=getTargetContext();
            JSONArray rows=new JSONArray().put(release("v1.23.0-preview.9",false,true)).put(release("v1.23.0-preview.12",false,true)).put(release("v1.23.0-preview.13",true,true));
            FolioUpdatePolicy.Version installed=FolioUpdatePolicy.Version.parse("1.23.0-preview.8");
            FolioUpdateRelease picked=FolioUpdateRelease.select(rows.toString(),installed,true);
            check(picked!=null&&picked.tag.equals("v1.23.0-preview.12"),"numeric preview and draft excluded");
            check(picked.checksum!=null&&picked.checksum.name.equals(picked.apk.name+".sha256"),"checksum companion bound");
            check(FolioUpdateRelease.select(rows.toString(),installed,false)==null,"stable channel ignores previews");
            check(FolioUpdateRelease.selectLatest(release("v1.23.0",false,false).toString(),installed).tag.equals("v1.23.0"),"separate stable response beyond preview page");
            rows.put(release("v1.23.0",false,false));
            check(FolioUpdateRelease.select(rows.toString(),installed,true).tag.equals("v1.23.0"),"stable supersedes preview");
            check(FolioUpdateRelease.select(rows.toString(),FolioUpdatePolicy.Version.parse("1.23.0"),true)==null,"older/same tags ignored");
            JSONObject invalid=release("v1.24.0",false,false);
            invalid.getJSONArray("assets").getJSONObject(0).put("browser_download_url","https://evil.example/Folio.apk");
            reject(()->FolioUpdateRelease.select(new JSONArray().put(invalid).toString(),installed,true),"wrong asset URL");
            JSONObject duplicate=release("v1.24.0",false,false);
            duplicate.getJSONArray("assets").put(asset("v1.24.0","Folio.apk",100,null));
            reject(()->FolioUpdateRelease.select(new JSONArray().put(duplicate).toString(),installed,true),"ambiguous APK");
            JSONObject wrongState=release("v1.24.0",false,false);wrongState.getJSONArray("assets").getJSONObject(0).put("state","new");
            reject(()->FolioUpdateRelease.select(new JSONArray().put(wrongState).toString(),installed,true),"unpublished asset");
            // Platform package archive inspection of the real installed test package; no installation.
            PackageInfo current=FolioUpdateArchive.installed(context);
            check(FolioUpdatePolicy.PACKAGE.equals(current.packageName),"installed package");
            FolioUpdatePolicy.Version currentVersion=FolioUpdatePolicy.Version.parse(current.versionName);
            String currentTag="v"+currentVersion.name();
            JSONObject sameMetadata=release(currentTag,false,currentVersion.prerelease());
            FolioUpdateRelease same=FolioUpdateRelease.select(new JSONArray().put(sameMetadata).toString(),FolioUpdatePolicy.Version.parse("0.0.0"),true);
            reject(()->FolioUpdateArchive.verify(context,new File(context.getApplicationInfo().sourceDir),same),"actual archive is not an upgrade");
            // Explicit narrow read-only provider. Fixture is intentionally not an APK.
            ProviderInfo provider=context.getPackageManager().resolveContentProvider(FolioUpdateProvider.AUTHORITY,0);
            check(provider!=null&&!provider.exported&&provider.grantUriPermissions,"private provider with per-URI permission");
            File dir=FolioUpdateProvider.directory(context);if(!dir.exists())check(dir.mkdirs(),"create private fixture directory");
            String token=UUID.randomUUID().toString().replace("-","");
            File ready=new File(dir,token+".apk");
            try{
                try(FileOutputStream file=new FileOutputStream(ready)){file.write(new byte[]{42});}
                Uri uri=FolioUpdateProvider.uri(ready);
                Intent installer=FolioUpdateInstaller.resolve(context.getPackageManager(),uri);
                check(installer.getComponent()!=null&&(installer.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0&&(installer.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==0,"explicit system installer with one read-only URI (not launched)");
                try(InputStream input=context.getContentResolver().openInputStream(uri)){check(input!=null&&input.read()==42,"one permitted path read");}
                reject(()->context.getContentResolver().openFileDescriptor(uri,"rw"),"provider write blocked");
                reject(()->context.getContentResolver().openFileDescriptor(Uri.parse("content://"+FolioUpdateProvider.AUTHORITY+"/apk/"+token+".part"),"r"),"partial file never exposed");
                reject(()->context.getContentResolver().openFileDescriptor(Uri.parse("content://"+FolioUpdateProvider.AUTHORITY+"/apk/%2e%2e"),"r"),"traversal rejected");
            }finally{ready.delete();}
            if(arguments!=null&&"true".equals(arguments.getString("fixtures"))){
                // Optional files generated only with the same embedded QA key or a distinct QA signer.
                // No production signing material and no fixture installation.
                File fixtures=embeddedFixtures(context);
                try{
                    FolioUpdateRelease newer=FolioUpdateRelease.select(new JSONArray().put(release("v1.23.0-preview.14",false,true)).toString(),currentVersion,true);
                    check(newer!=null,"positive fixture release above installed preview.13");
                    check(FolioUpdateArchive.verify(context,new File(fixtures,"valid.apk"),newer)==55,"actual newer APK signed by installed QA key");
                    for(String name:new String[]{"wrong-signer","wrong-package","downgrade","wrong-tag","tampered","unsigned"}){
                        File fixture=new File(fixtures,name+".apk");
                        check(fixture.isFile(),"fixture present "+name);
                        reject(()->FolioUpdateArchive.verify(context,fixture,newer),"actual invalid APK "+name);
                    }
                }finally{cleanFixtures(fixtures);}
            }
            passed=true;
        }catch(Throwable failure){StringWriter trace=new StringWriter();failure.printStackTrace(new PrintWriter(trace));result.putString("failure",trace.toString());}
        result.putString("stream",(passed?"PASS ":"FAIL ")+checks+" native updater policy/JSON/archive/provider checks\n"+result.getString("failure","")+"\n");
        finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
