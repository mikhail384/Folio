package ru.folio.notes;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Bounded, buffered persistence I/O shared by interactive saves and .folio backups. */
final class FolioStreams {
    static final int BUFFER_BYTES=65536;
    private FolioStreams(){}

    interface Assets { File resolve(String name)throws IOException; }

    // Keep the caller's stream open. This also keeps AtomicFile's commit/rollback ownership intact.
    static void writeDocument(Ink.Doc doc,OutputStream output)throws IOException{
        Writer writer=new BufferedWriter(new OutputStreamWriter(output,StandardCharsets.UTF_8),32768);
        InkJsonWriter.write(doc,writer);
        writer.flush();
    }

    /** Test the limit before writing the next chunk; never allocate proportional to the payload. */
    static long copyBounded(InputStream input,OutputStream output,long max,byte[] buffer)throws IOException{
        if(input==null)throw new IOException("Файл недоступен");
        if(max<0||buffer.length==0)throw new IllegalArgumentException("Invalid transfer limit/buffer");
        long count=0;
        int n;
        while((n=input.read(buffer))!=-1){
            // Some custom provider streams occasionally return zero for a non-empty read.
            if(n==0){int value=input.read();if(value==-1)break;buffer[0]=(byte)value;n=1;}
            if(n>max-count)throw new IOException("Файл превышает допустимый размер");
            output.write(buffer,0,n);count+=n;
        }
        return count;
    }

    static byte[] readBounded(InputStream input,long max)throws IOException{
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        copyBounded(input,output,max,new byte[BUFFER_BYTES]);
        return output.toByteArray();
    }

    static void exportArchive(Ink.Doc doc,OutputStream output,Assets assets)throws IOException{
        // ZIP writes compressed data in small chunks; batch writes to documents providers.
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(output,BUFFER_BYTES))){
            zip.setLevel(Deflater.BEST_SPEED);
            zip.putNextEntry(new ZipEntry("document.json"));writeDocument(doc,zip);zip.closeEntry();
            HashSet<String> names=new HashSet<>();
            for(Ink.Page p:doc.pages)if(!p.background.isEmpty())names.add(p.background);
            for(Ink.Audio audio:doc.audio)names.add(audio.file);
            byte[] buffer=new byte[BUFFER_BYTES];
            for(String name:names){
                // Images/audio are already encoded. Level 0 is still a normal ZIP DEFLATED
                // entry (streaming CRC), without the CPU cost or a separate CRC/read pass.
                zip.setLevel(name.endsWith(".png")||name.endsWith(".jpg")||name.endsWith(".m4a")?Deflater.NO_COMPRESSION:Deflater.BEST_SPEED);
                zip.putNextEntry(new ZipEntry("assets/"+name));
                try(InputStream input=new FileInputStream(assets.resolve(name))){copyBounded(input,zip,Long.MAX_VALUE,buffer);}
                zip.closeEntry();
            }
        }
    }
}
