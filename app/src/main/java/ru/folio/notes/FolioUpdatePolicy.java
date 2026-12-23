package ru.folio.notes;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.regex.*;

/** Pure policy; no credentials, arbitrary repositories, UI or device actions. */
final class FolioUpdatePolicy {
    static final String PACKAGE="ru.folio.notes", REPO="mikhail384/Folio";
    static final URI RELEASES=URI.create("https://api.github.com/repos/"+REPO+"/releases?per_page=30&page=1");
    static final URI STABLE=URI.create("https://api.github.com/repos/"+REPO+"/releases/latest");
    static final long MAX_APK=256L*1024*1024, MAX_JSON=4L*1024*1024, MAX_CHECKSUM=4096, CHECK_INTERVAL=24L*60*60*1000;
    private static final Pattern VERSION=Pattern.compile("v?(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})(?:-preview\\.([1-9][0-9]{0,8}))?");
    private static final Set<String> ASSET_HOSTS=Collections.unmodifiableSet(new HashSet<>(Arrays.asList("release-assets.githubusercontent.com","objects.githubusercontent.com","github-releases.githubusercontent.com")));
    static final class Version implements Comparable<Version>{
        final int major,minor,patch,preview; // -1 denotes a stable release
        Version(int a,int b,int c,int p){major=a;minor=b;patch=c;preview=p;}
        static Version parse(String value){
            if(value==null)return null;Matcher match=VERSION.matcher(value);
            if(!match.matches())return null;
            return new Version(Integer.parseInt(match.group(1)),Integer.parseInt(match.group(2)),Integer.parseInt(match.group(3)),match.group(4)==null?-1:Integer.parseInt(match.group(4)));
        }
        boolean prerelease(){return preview>=0;}
        String name(){return major+"."+minor+"."+patch+(prerelease()?"-preview."+preview:"");}
        @Override public int compareTo(Version b){int n=Integer.compare(major,b.major);if(n==0)n=Integer.compare(minor,b.minor);if(n==0)n=Integer.compare(patch,b.patch);if(n==0)n=Integer.compare(preview<0?Integer.MAX_VALUE:preview,b.preview<0?Integer.MAX_VALUE:b.preview);return n;}
    }
    static boolean newer(Version installed,Version incoming,boolean previewEnabled){return installed!=null&&incoming!=null&&(previewEnabled||!incoming.prerelease())&&incoming.compareTo(installed)>0;}
    static String installBlock(boolean penBusy,boolean recording,boolean handwritingDraft){
        if(recording)return "Сначала сохраните и завершите аудиозапись";
        if(handwritingDraft)return "Сначала завершите сохранение образца почерка";
        if(penBusy)return "Сначала завершите текущий штрих или выделение";
        return null;
    }
    static boolean due(long now,long last){return last<=0||now>=last&&now-last>=CHECK_INTERVAL;}
    static String apkName(Version version){return "Folio-"+version.name()+".apk";}
    static URI assetUri(String tag,String name)throws IOException{
        Version parsed=Version.parse(tag);
        if(parsed==null||!(name.equals(apkName(parsed))||name.equals("Folio.apk")||name.equals(apkName(parsed)+".sha256")||name.equals("Folio.apk.sha256")))throw new IOException("Недопустимый файл релиза");
        return URI.create("https://github.com/"+REPO+"/releases/download/"+tag+"/"+name);
    }
    static boolean secure(URI uri){return uri!=null&&"https".equalsIgnoreCase(uri.getScheme())&&uri.getHost()!=null&&uri.getUserInfo()==null&&uri.getFragment()==null&&(uri.getPort()==-1||uri.getPort()==443);}
    static boolean allowed(URI uri,URI origin,boolean asset){
        if(!secure(uri))return false;
        if(!asset)return uri.equals(origin)&&(RELEASES.equals(origin)||STABLE.equals(origin));
        if(!validAssetOrigin(origin))return false;
        if(uri.equals(origin))return true;
        return ASSET_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))&&uri.getRawPath()!=null&&!uri.getRawPath().isEmpty();
    }
    private static boolean validAssetOrigin(URI origin){
        if(!secure(origin)||!"github.com".equals(origin.getHost())||origin.getRawQuery()!=null)return false;
        String prefix="/"+REPO+"/releases/download/",path=origin.getRawPath();
        if(path==null||!path.startsWith(prefix))return false;
        String[] parts=path.substring(prefix.length()).split("/",-1);
        if(parts.length!=2)return false;
        try{return assetUri(parts[0],parts[1]).equals(origin);}catch(IOException|IllegalArgumentException ex){return false;}
    }
    static URI redirect(URI current,String location,URI origin,boolean asset)throws IOException{
        if(location==null||location.length()>32768)throw new IOException("Некорректное перенаправление");
        try{URI next=current.resolve(new URI(location));if(!allowed(next,origin,asset))throw new IOException("Недопустимый адрес перенаправления");return next;}
        catch(URISyntaxException|IllegalArgumentException ex){throw new IOException("Некорректное перенаправление",ex);}
    }
    static String digest(String value)throws IOException{
        if(value==null||value.isEmpty())return null;
        if(!value.matches("sha256:[0-9a-fA-F]{64}"))throw new IOException("Некорректная контрольная сумма GitHub");
        return value.substring(7).toLowerCase(Locale.ROOT);
    }
    static String checksum(String text,String expectedName)throws IOException{
        // A single conventional sha256sum line, bound to this exact APK.
        if(text==null||text.length()>MAX_CHECKSUM)throw new IOException("Некорректный checksum");
        String line=text.replaceFirst("\\r?\\n$","");
        Matcher m=Pattern.compile("^([0-9a-fA-F]{64}) [ *]("+Pattern.quote(expectedName)+")$").matcher(line);
        if(!m.matches())throw new IOException("Контрольная сумма другого файла");
        return m.group(1).toLowerCase(Locale.ROOT);
    }
    static String reconcile(String fromApi,String fromSidecar)throws IOException{
        if(fromApi!=null&&fromSidecar!=null&&!fromApi.equals(fromSidecar))throw new IOException("Контрольные суммы релиза не совпадают");
        String verified=fromApi!=null?fromApi:fromSidecar;
        if(verified==null)throw new IOException("Релиз не содержит SHA-256");
        return verified;
    }
    static String hex(byte[] bytes){char[] digit="0123456789abcdef".toCharArray(),out=new char[bytes.length*2];for(int i=0;i<bytes.length;i++){int v=bytes[i]&255;out[i*2]=digit[v>>>4];out[i*2+1]=digit[v&15];}return new String(out);}
    static String sha256(byte[] bytes)throws GeneralSecurityException{return hex(MessageDigest.getInstance("SHA-256").digest(bytes));}
    static boolean unique(List<String> value){if(value==null||value.isEmpty())return false;for(String item:value)if(item==null||!item.matches("[0-9a-f]{64}"))return false;return new HashSet<>(value).size()==value.size();}
    /** Inputs are Android-verified certificate hashes, not metadata from GitHub. */
    static boolean signers(List<String> installed,List<String> incoming,List<String> installedHistory,List<String> incomingHistory,boolean lineageSupported){
        if(!unique(installed)||!unique(incoming))return false;
        if(installed.size()!=1||incoming.size()!=1)return installed.size()==incoming.size()&&new HashSet<>(installed).equals(new HashSet<>(incoming));
        if(installed.get(0).equals(incoming.get(0)))return true;
        if(!lineageSupported||!unique(installedHistory)||!unique(incomingHistory))return false;
        if(!installedHistory.get(installedHistory.size()-1).equals(installed.get(0))||!incomingHistory.get(incomingHistory.size()-1).equals(incoming.get(0)))return false;
        // Only a forward extension of the installed, cryptographically verified lineage.
        if(incomingHistory.size()<=installedHistory.size())return false;
        return incomingHistory.subList(0,installedHistory.size()).equals(installedHistory);
    }
    static void validateArchive(String packageName,long installedCode,long incomingCode,String archiveVersion,Version released)throws IOException{
        if(!PACKAGE.equals(packageName))throw new IOException("APK другого приложения");
        if(installedCode<0||incomingCode<=installedCode)throw new IOException("Версия APK не новее установленной");
        if(released==null||!released.name().equals(archiveVersion))throw new IOException("Версия APK не совпадает с тегом релиза");
    }
    static final class Cancel {
        private volatile boolean cancelled;
        private volatile HttpURLConnection current;
        synchronized void bind(HttpURLConnection connection)throws InterruptedIOException{check();current=connection;}
        synchronized void unbind(HttpURLConnection connection){if(current==connection)current=null;}
        void cancel(){
            final HttpURLConnection active;
            synchronized(this){cancelled=true;active=current;}
            // Some platform implementations may block in disconnect(); never do that on the pen/UI thread.
            if(active!=null){Thread interrupt=new Thread(()->{try{active.disconnect();}catch(RuntimeException ignored){}},"Folio update cancel");interrupt.setDaemon(true);interrupt.start();}
        }
        boolean cancelled(){return cancelled;}
        void check()throws InterruptedIOException{if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Отменено");}
    }
    interface Progress{void bytes(long count,long expected);}
    static String copy(InputStream input,OutputStream output,long expected,long limit,String expectedHash,Cancel cancel,Progress progress,long deadline)throws IOException,GeneralSecurityException{
        if(limit<=0||expected==0||expected>limit)throw new IOException("Недопустимый размер файла");
        MessageDigest hash=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[32768];long total=0;int n;
        while(true){
            cancel.check();if(System.nanoTime()>deadline)throw new InterruptedIOException("Истекло время загрузки");
            n=input.read(buffer);if(n<0)break;if(n==0)continue;
            total+=n;if(total>limit||expected>=0&&total>expected)throw new IOException("Файл превышает ожидаемый размер");
            output.write(buffer,0,n);hash.update(buffer,0,n);if(progress!=null)progress.bytes(total,expected);
        }
        cancel.check();if(expected>=0&&total!=expected)throw new EOFException("Файл загружен не полностью");
        String actual=hex(hash.digest());if(expectedHash!=null&&!MessageDigest.isEqual(actual.getBytes(StandardCharsets.US_ASCII),expectedHash.getBytes(StandardCharsets.US_ASCII)))throw new IOException("Контрольная сумма не совпадает");
        output.flush();return actual;
    }
    private FolioUpdatePolicy(){}
}
