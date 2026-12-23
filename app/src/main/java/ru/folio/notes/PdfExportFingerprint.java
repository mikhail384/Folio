package ru.folio.notes;

import java.io.*;
import java.security.*;
import java.util.*;

/** Stable, versioned cache keys covering the actual ordered render input, not Java object identity. */
final class PdfExportFingerprint {
    // Bump when rendering, PDF dimensions, or material semantics change.
    private static final int REVISION=2;
    private static final char[] HEX="0123456789abcdef".toCharArray();
    private final FolioStreams.Assets assets;
    private final HashMap<String,byte[]> assetsInThisExport=new HashMap<>();
    PdfExportFingerprint(FolioStreams.Assets assets){this.assets=assets;}

    String page(Ink.Page p)throws IOException{
        Hasher h=new Hasher();h.number(REVISION);
        h.string(p.id);h.string(p.pattern);h.string(p.background);h.number(p.paper);h.number(p.lines);
        h.number(p.width);h.number(p.height);h.number(p.spacing);h.number(p.infinite?1:0);
        if(!p.background.isEmpty())h.bytes(asset(p.background));
        h.number(p.layers.size());
        for(Ink.Layer layer:p.layers){h.string(layer.id);h.number(layer.visible?1:0);}
        h.number(p.strokes.size());
        // Preserve compositing order, every point and eraser sweep; no sampling of geometry.
        for(Ink.Stroke s:p.strokes){
            h.string(s.tool);h.string(s.layer);h.string(s.text);h.number(s.color);h.number(s.width);
            h.number(s.texture);h.number(s.revealed?1:0);h.number(s.points.size());h.number(s.cuts.size());
            for(Ink.Pt point:s.points){h.number(point.x);h.number(point.y);h.number(point.p);h.number(point.tilt);h.number(point.angle);h.number(point.azimuth);}
            for(Ink.Cut cut:s.cuts){h.number(cut.x);h.number(cut.y);h.number(cut.r);h.number(cut.z);h.number(cut.w);}
        }
        return hex(h.finish());
    }

    static String document(String[] pages){
        Hasher h=new Hasher();h.number(REVISION);h.number(pages.length);for(String page:pages)h.string(page);
        return hex(h.finish());
    }

    private byte[] asset(String name)throws IOException{
        byte[] cached=assetsInThisExport.get(name);if(cached!=null)return cached;
        MessageDigest hash=digest();byte[] buffer=new byte[FolioStreams.BUFFER_BYTES];
        try(InputStream input=new FileInputStream(assets.resolve(name))){int n;while((n=input.read(buffer))!=-1)hash.update(buffer,0,n);}
        byte[] result=hash.digest();assetsInThisExport.put(name,result);return result;
    }

    private static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    private static String hex(byte[] hash){char[] result=new char[hash.length*2];for(int i=0;i<hash.length;i++){int b=hash[i]&255;result[i*2]=HEX[b>>>4];result[i*2+1]=HEX[b&15];}return new String(result);}

    /** Pack numeric values without allocating a new array or making a native digest call per point. */
    private static final class Hasher {
        final MessageDigest hash=digest();final byte[] buffer=new byte[16384];int offset;
        void flush(){if(offset>0){hash.update(buffer,0,offset);offset=0;}}
        void number(int n){if(offset>buffer.length-4)flush();buffer[offset++]=(byte)(n>>>24);buffer[offset++]=(byte)(n>>>16);buffer[offset++]=(byte)(n>>>8);buffer[offset++]=(byte)n;}
        void number(float n){number(Float.floatToIntBits(n));}
        void string(String s){number(s==null?-1:s.length());if(s!=null)for(int i=0;i<s.length();i++)number(s.charAt(i));}
        void bytes(byte[] value){number(value.length);flush();hash.update(value);}
        byte[] finish(){flush();return hash.digest();}
    }
}
