package ru.folio.notes;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Offline synthetic vectors; no network, OS installer or personal data. */
public final class FolioUpdatePolicyTests {
    static int checks;
    interface Throwing {void run()throws Exception;}
    static void check(boolean ok,String name){checks++;if(!ok)throw new AssertionError(name);}
    static void rejected(Throwing action,String label){checks++;try{action.run();}catch(Exception expected){return;}throw new AssertionError("Accepted: "+label);}
    static FolioUpdatePolicy.Version v(String name){return FolioUpdatePolicy.Version.parse(name);}
    static String cert(char value){char[] s=new char[64];Arrays.fill(s,value);return new String(s);}
    static List<String> chain(String... items){return Arrays.asList(items);}
    static final class Fake extends HttpURLConnection {
        final int status;final byte[] bytes;final String location,encoding;final long size;boolean disconnected,opened;
        Fake(URI uri,int status,byte[] bytes,String redirect,String encoding,long size)throws Exception{super(uri.toURL());this.status=status;this.bytes=bytes;this.location=redirect;this.encoding=encoding;this.size=size;}
        @Override public int getResponseCode(){return status;}
        @Override public String getHeaderField(String name){return "Location".equals(name)?location:null;}
        @Override public String getContentEncoding(){return encoding;}
        @Override public long getContentLengthLong(){return size;}
        @Override public InputStream getInputStream(){opened=true;return new ByteArrayInputStream(bytes);}
        @Override public void connect(){}
        @Override public void disconnect(){disconnected=true;}
        @Override public boolean usingProxy(){return false;}
    }
    static void copy(byte[] bytes,long expected,long limit,String sha,FolioUpdatePolicy.Cancel cancel,FolioUpdatePolicy.Progress progress)throws Exception{
        FolioUpdatePolicy.copy(new ByteArrayInputStream(bytes),new ByteArrayOutputStream(),expected,limit,sha,cancel,progress,System.nanoTime()+1_000_000_000L);
    }
    static void versions(){
        check(v("v1.23.0-preview.12").compareTo(v("1.23.0-preview.9"))>0,"numeric preview order");
        check(v("1.23.0").compareTo(v("1.23.0-preview.99"))>0,"stable supersedes preview");
        check(FolioUpdatePolicy.newer(v("1.23.0-preview.13"),v("1.23.0"),false),"preview may upgrade stable");
        check(!FolioUpdatePolicy.newer(v("1.23.0-preview.13"),v("1.23.0-preview.12"),true),"older preview");
        check(!FolioUpdatePolicy.newer(v("1.23.0"),v("1.24.0-preview.1"),false),"stable blocks prerelease");
        check(FolioUpdatePolicy.newer(v("1.23.0"),v("1.24.0-preview.1"),true),"preview opt-in");
        check(!FolioUpdatePolicy.newer(v("1.23.0"),v("1.23.0"),true),"same version");
        check(FolioUpdatePolicy.installBlock(false,false,false)==null,"no active user work");
        check(FolioUpdatePolicy.installBlock(true,false,false)!=null,"active gesture blocks install");
        check(FolioUpdatePolicy.installBlock(false,true,false).contains("аудиозапись"),"audio recording blocks installer/settings");
        check(FolioUpdatePolicy.installBlock(false,false,true).contains("почерка"),"handwriting draft blocks installer/settings");
        for(String invalid:new String[]{"1.2","v01.2.3","1.2.3-beta.1","1.2.3-preview.00","1.2.3-preview.0","1.2.3-preview.-5","1.2.3+commit","1.2.3/../x","9999999999.1.1"})check(v(invalid)==null,"reject tag "+invalid);
        check(FolioUpdatePolicy.due(123,0),"first check");
        check(!FolioUpdatePolicy.due(200,201),"clock rollback");
        check(!FolioUpdatePolicy.due(100+FolioUpdatePolicy.CHECK_INTERVAL-1,100),"throttled");
        check(FolioUpdatePolicy.due(100+FolioUpdatePolicy.CHECK_INTERVAL,100),"due at 24h");
    }
    static void signing()throws Exception{
        String a=cert('a'),b=cert('b'),c=cert('c'),d=cert('d');
        check(FolioUpdatePolicy.signers(chain(a),chain(a),null,null,false),"legacy exact");
        check(!FolioUpdatePolicy.signers(chain(a),chain(b),null,null,false),"legacy rotated blocked");
        check(!FolioUpdatePolicy.signers(chain(a),chain(b),chain(a),chain(b),true),"unrelated signer");
        check(FolioUpdatePolicy.signers(chain(a),chain(b),chain(a),chain(a,b),true),"forward rotation");
        check(FolioUpdatePolicy.signers(chain(b),chain(c),chain(a,b),chain(a,b,c),true),"forward prefix");
        check(!FolioUpdatePolicy.signers(chain(b),chain(a),chain(a,b),chain(a),true),"rollback rejected");
        check(!FolioUpdatePolicy.signers(chain(b),chain(c),chain(a,b),chain(d,b,c),true),"forked lineage rejected");
        check(!FolioUpdatePolicy.signers(chain(b),chain(c),chain(a,b),chain(a,b,c,b),true),"repeated certificate");
        check(!FolioUpdatePolicy.signers(chain(b),chain(c),chain(a,b),chain(a,b),true),"last signer mismatch");
        check(!FolioUpdatePolicy.signers(chain(a),Collections.emptyList(),chain(a),null,true),"unsigned");
        check(!FolioUpdatePolicy.signers(chain(a),chain(a,b),null,null,true),"multi change");
        check(FolioUpdatePolicy.signers(chain(a,b),chain(b,a),null,null,true),"multiple signers exact unordered");
        check(!FolioUpdatePolicy.signers(chain(a,b),chain(a,c),null,null,true),"multiple mismatch");
        check(!FolioUpdatePolicy.signers(chain(a,a),chain(a),null,null,true),"duplicate installed signer");
        FolioUpdatePolicy.validateArchive("ru.folio.notes",54,55,"1.23.0-preview.14",v("v1.23.0-preview.14"));check(true,"archive match");
        rejected(()->FolioUpdatePolicy.validateArchive("ru.not.folio",54,55,"1.23.0-preview.14",v("1.23.0-preview.14")),"wrong package");
        rejected(()->FolioUpdatePolicy.validateArchive("ru.folio.notes",54,54,"1.23.0-preview.14",v("1.23.0-preview.14")),"same versionCode");
        rejected(()->FolioUpdatePolicy.validateArchive("ru.folio.notes",54,53,"1.23.0-preview.14",v("1.23.0-preview.14")),"downgrade code");
        rejected(()->FolioUpdatePolicy.validateArchive("ru.folio.notes",54,55,"1.23.0-preview.13",v("1.23.0-preview.14")),"tag mismatch");
    }
    static void urls()throws Exception{
        URI origin=FolioUpdatePolicy.assetUri("v1.23.0-preview.14","Folio-1.23.0-preview.14.apk");
        check(FolioUpdatePolicy.allowed(origin,origin,true),"official release asset");
        check(FolioUpdatePolicy.allowed(FolioUpdatePolicy.RELEASES,FolioUpdatePolicy.RELEASES,false),"API preview list");
        check(FolioUpdatePolicy.allowed(FolioUpdatePolicy.STABLE,FolioUpdatePolicy.STABLE,false),"API stable endpoint independent of preview page");
        check(!FolioUpdatePolicy.allowed(FolioUpdatePolicy.RELEASES,FolioUpdatePolicy.STABLE,false),"stable endpoint cannot redirect into preview list");
        rejected(()->FolioUpdatePolicy.assetUri("v1.23.0","Other.apk"),"unrelated asset");
        for(String bad:new String[]{"http://release-assets.githubusercontent.com/d","https://release-assets.githubusercontent.com.evil.example/d","https://release-assets.githubusercontent.com:8443/d","https://user@release-assets.githubusercontent.com/d","https://release-assets.githubusercontent.com/d#x","https://evil.example/","https://github.com/other/project/releases/download/v1.0.0/Folio.apk","https://github.com/mikhail384/Folio/releases/download/v1.23.0-preview.14/Other.apk"})
            rejected(()->FolioUpdatePolicy.redirect(origin,bad,origin,true),"redirect "+bad);
        for(String host:new String[]{"release-assets.githubusercontent.com","objects.githubusercontent.com","github-releases.githubusercontent.com"})
            check(FolioUpdatePolicy.allowed(FolioUpdatePolicy.redirect(origin,"https://"+host+"/payload?token=short",origin,true),origin,true),"allowed official asset host "+host);
        URI foreign=URI.create("https://github.com/other/project/releases/download/v1.0.0/Folio.apk");
        check(!FolioUpdatePolicy.allowed(foreign,foreign,true),"foreign initial origin");
        rejected(()->FolioUpdatePolicy.redirect(FolioUpdatePolicy.RELEASES,"https://api.github.com/repos/other/project/releases",FolioUpdatePolicy.RELEASES,false),"API repository redirect");
    }
    static void transport()throws Exception{
        byte[] fixture="synthetic test APK bytes".getBytes(StandardCharsets.UTF_8);String sha=FolioUpdatePolicy.sha256(fixture),name="Folio-1.23.0-preview.14.apk";
        String sidecar=sha+"  "+name+"\n";
        check(FolioUpdatePolicy.checksum(sidecar,name).equals(sha),"exact .sha256");
        check(FolioUpdatePolicy.checksum(sha+" *"+name+"\r\n",name).equals(sha),"CRLF binary .sha256");
        check(FolioUpdatePolicy.digest("sha256:"+sha.toUpperCase(Locale.ROOT)).equals(sha),"Github digest");
        rejected(()->FolioUpdatePolicy.checksum(sha+"  Other.apk\n",name),"checksum wrong file");
        rejected(()->FolioUpdatePolicy.checksum(sidecar+sidecar,name),"ambiguous checksum");
        rejected(()->FolioUpdatePolicy.digest("md5:"+sha),"wrong digest algorithm");
        rejected(()->FolioUpdatePolicy.reconcile(sha,cert('a')),"hash disagreement");
        rejected(()->FolioUpdatePolicy.reconcile(null,null),"missing all SHA sources");
        check(FolioUpdatePolicy.reconcile(sha,sha).equals(sha),"matching hashes");
        copy(fixture,fixture.length,fixture.length,sha,new FolioUpdatePolicy.Cancel(),null);check(true,"stream bytes verified");
        rejected(()->copy(fixture,fixture.length+1,fixture.length+1,sha,new FolioUpdatePolicy.Cancel(),null),"truncated download");
        rejected(()->copy(fixture,fixture.length-1,fixture.length,sha,new FolioUpdatePolicy.Cancel(),null),"oversized body");
        rejected(()->copy(fixture,fixture.length,fixture.length,cert('b'),new FolioUpdatePolicy.Cancel(),null),"sha mismatch");
        FolioUpdatePolicy.Cancel cancelled=new FolioUpdatePolicy.Cancel();cancelled.cancel();
        rejected(()->copy(fixture,fixture.length,fixture.length,sha,cancelled,null),"cancel before copy");
        FolioUpdatePolicy.Cancel mid=new FolioUpdatePolicy.Cancel();
        rejected(()->copy(new byte[100000],100000,100000,null,mid,(count,total)->mid.cancel()),"cancel mid-copy");
        URI origin=FolioUpdatePolicy.assetUri("v1.23.0-preview.14",name),redirect=URI.create("https://release-assets.githubusercontent.com/file?token=short");
        Fake first=new Fake(origin,302,new byte[0],redirect.toString(),null,0),second=new Fake(redirect,200,fixture,null,null,fixture.length);
        int[] opened={0};FolioUpdateTransport client=new FolioUpdateTransport(uri->{opened[0]++;return uri.equals(origin)?first:second;});
        ByteArrayOutputStream result=new ByteArrayOutputStream();
        check(client.transfer(origin,true,fixture.length,100,sha,new FolioUpdatePolicy.Cancel(),null,result).equals(sha),"redirect transfer digest");
        check(Arrays.equals(fixture,result.toByteArray())&&opened[0]==2&&first.disconnected&&second.disconnected&&!first.opened&&second.opened,"exact response and release resources");
        check(!first.getInstanceFollowRedirects()&&!second.getInstanceFollowRedirects(),"manual redirect");
        for(int code:new int[]{403,429,500,404,206}){
            Fake failure=new Fake(origin,code,fixture,null,null,fixture.length);
            rejected(()->new FolioUpdateTransport(uri->failure).transfer(origin,true,fixture.length,100,sha,new FolioUpdatePolicy.Cancel(),null,new ByteArrayOutputStream()),"HTTP "+code);
            check(failure.disconnected&&!failure.opened,"failure closes without content");
        }
        Fake wrongLength=new Fake(origin,200,fixture,null,null,fixture.length+1);
        rejected(()->new FolioUpdateTransport(uri->wrongLength).transfer(origin,true,fixture.length,100,sha,new FolioUpdatePolicy.Cancel(),null,new ByteArrayOutputStream()),"metadata content length mismatch");
        Fake encoded=new Fake(origin,200,fixture,null,"gzip",fixture.length);
        rejected(()->new FolioUpdateTransport(uri->encoded).transfer(origin,true,fixture.length,100,sha,new FolioUpdatePolicy.Cancel(),null,new ByteArrayOutputStream()),"unexpected encoding");
        Fake evil=new Fake(origin,302,new byte[0],"https://evil.example/file",null,0);
        int[] requests={0};rejected(()->new FolioUpdateTransport(uri->{requests[0]++;return evil;}).transfer(origin,true,fixture.length,100,sha,new FolioUpdatePolicy.Cancel(),null,new ByteArrayOutputStream()),"evil redirect");
        check(requests[0]==1,"evil host never contacted");
        Fake repeating=new Fake(origin,302,new byte[0],origin.toString(),null,0);requests[0]=0;
        rejected(()->new FolioUpdateTransport(uri->{requests[0]++;return repeating;}).transfer(origin,true,fixture.length,100,sha,new FolioUpdatePolicy.Cancel(),null,new ByteArrayOutputStream()),"redirect loop");
        check(requests[0]==6,"bounded hops");
        Fake noStable=new Fake(FolioUpdatePolicy.STABLE,404,new byte[0],null,null,0);
        checks++;try{new FolioUpdateTransport(uri->noStable).text(FolioUpdatePolicy.STABLE,false,-1,1024,null,new FolioUpdatePolicy.Cancel());throw new AssertionError("Expected no stable");}
        catch(FolioUpdateTransport.NoStableRelease expected){}
        Fake apiMissing=new Fake(FolioUpdatePolicy.RELEASES,404,new byte[0],null,null,0);
        checks++;try{new FolioUpdateTransport(uri->apiMissing).text(FolioUpdatePolicy.RELEASES,false,-1,1024,null,new FolioUpdatePolicy.Cancel());throw new AssertionError("Missing API accepted");}
        catch(FolioUpdateTransport.NoStableRelease wrong){throw new AssertionError("Missing list is not missing stable");}catch(IOException expected){}
    }
    static void safety(){
        FolioSaveSafety ledger=new FolioSaveSafety();check(ledger.safe(),"clean saves");
        long a=ledger.begin("a"),b=ledger.begin("b");check(!ledger.safe(),"pending other doc");
        ledger.finish("a",a,false);ledger.finish("b",b,true);check(!ledger.safe(),"failed inactive doc survives other success");
        long retry=ledger.begin("a");ledger.finish("a",retry,true);check(ledger.safe(),"successful newer save clears failure");
        long previous=ledger.begin("a");ledger.failedSnapshot("a");ledger.finish("a",previous,true);check(!ledger.safe(),"old success cannot clear newer capture failure");
        long fresh=ledger.begin("a");ledger.finish("a",fresh,true);check(ledger.safe(),"fresh retry");
        long old=ledger.begin("a"),newer=ledger.begin("a");ledger.finish("a",newer,true);check(!ledger.safe(),"older pending other store");
        ledger.finish("a",old,true);check(!ledger.safe(),"out of order persisted snapshot blocks");
        fresh=ledger.begin("a");ledger.finish("a",fresh,true);check(ledger.safe(),"fresh full save resolves out of order");
        FolioSaveSafety invalid=new FolioSaveSafety();invalid.finish("unknown",1,true);check(!invalid.safe(),"unknown completion fail closed");
    }
    public static void main(String[] args)throws Exception{versions();signing();urls();transport();safety();System.out.println("PASS "+checks+" updater policy, signer, HTTPS redirect, checksum, cancellation and synthetic transfer checks");}
}
