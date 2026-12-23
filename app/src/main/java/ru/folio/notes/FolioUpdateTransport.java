package ru.folio.notes;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;

/** Explicit HTTPS redirects with a closed host allowlist; never forwards credentials. */
final class FolioUpdateTransport {
    interface Connections { HttpURLConnection open(URI uri)throws IOException; }
    static final class NoStableRelease extends IOException {}
    private final Connections connections;
    FolioUpdateTransport(){this(uri->(HttpURLConnection)uri.toURL().openConnection());}
    FolioUpdateTransport(Connections connections){this.connections=connections;}

    String text(URI origin,boolean asset,long expected,long limit,String sha,FolioUpdatePolicy.Cancel cancel)throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        transfer(origin,asset,expected,limit,sha,cancel,null,out);
        return new String(out.toByteArray(),StandardCharsets.UTF_8);
    }

    String transfer(URI origin,boolean asset,long expected,long limit,String sha,FolioUpdatePolicy.Cancel cancel,
                    FolioUpdatePolicy.Progress progress,OutputStream output)throws IOException,GeneralSecurityException{
        URI current=origin;long deadline=System.nanoTime()+10L*60*1_000_000_000L;
        for(int hops=0;hops<=5;hops++){
            cancel.check();
            if(!FolioUpdatePolicy.allowed(current,origin,asset))throw new IOException("Недопустимый адрес обновления");
            HttpURLConnection connection=connections.open(current);
            try{
                cancel.bind(connection);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty("User-Agent","Folio-Android-Updater");
                connection.setRequestProperty("Accept-Encoding","identity");
                if(!asset){connection.setRequestProperty("Accept","application/vnd.github+json");connection.setRequestProperty("X-GitHub-Api-Version","2022-11-28");}
                connection.setRequestMethod("GET");
                int status=connection.getResponseCode();
                if(status==301||status==302||status==303||status==307||status==308){
                    if(hops==5)throw new IOException("Слишком много перенаправлений");
                    current=FolioUpdatePolicy.redirect(current,connection.getHeaderField("Location"),origin,asset);continue;
                }
                if(status==404&&!asset&&FolioUpdatePolicy.STABLE.equals(origin))throw new NoStableRelease();
                if(status==403||status==429)throw new IOException("GitHub временно ограничил запросы. Повторите позже");
                if(status!=200)throw new IOException("Ошибка GitHub: HTTP "+status);
                String encoding=connection.getContentEncoding();
                if(encoding!=null&&!encoding.isEmpty()&&!"identity".equalsIgnoreCase(encoding))throw new IOException("Неожиданное кодирование файла");
                long declared=connection.getContentLengthLong();
                if(declared>limit||expected>=0&&declared>=0&&declared!=expected)throw new IOException("Размер ответа не совпадает с релизом");
                try(InputStream input=connection.getInputStream()){
                    return FolioUpdatePolicy.copy(input,output,expected,limit,sha,cancel,progress,deadline);
                }
            }finally{cancel.unbind(connection);connection.disconnect();}
        }
        throw new IOException("Недопустимое перенаправление");
    }
}
