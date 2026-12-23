package ru.folio.notes;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;

/** Only grants an explicit installer URI for a single verified, private APK. */
public final class FolioUpdateProvider extends ContentProvider {
    static final String AUTHORITY="ru.folio.notes.updates", MIME="application/vnd.android.package-archive";
    static File directory(Context context){return new File(context.getCacheDir(),"folio-updates");}
    static Uri uri(File file){return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("apk").appendPath(file.getName()).build();}
    @Override public boolean onCreate(){return true;}
    static boolean readyName(String name){return name!=null&&name.matches("[0-9a-f]{32}\\.apk");}
    private File file(Uri uri)throws FileNotFoundException{
        try{
            if(uri==null||!"content".equals(uri.getScheme())||!AUTHORITY.equals(uri.getAuthority())||uri.getQuery()!=null||uri.getFragment()!=null)throw new FileNotFoundException();
            List<String> path=uri.getPathSegments();
            if(path.size()!=2||!"apk".equals(path.get(0))||!readyName(path.get(1)))throw new FileNotFoundException();
            File root=directory(getContext()).getCanonicalFile(),target=new File(root,path.get(1)).getCanonicalFile();
            if(!root.equals(target.getParentFile())||!target.getName().equals(path.get(1))||!target.isFile())throw new FileNotFoundException();
            return target;
        }catch(IOException ex){throw new FileNotFoundException("APK недоступен");}
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException("Только чтение");
        return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        File file;try{file=file(uri);}catch(FileNotFoundException ex){return null;}
        String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        MatrixCursor cursor=new MatrixCursor(columns,1);Object[] row=new Object[columns.length];
        for(int i=0;i<columns.length;i++){
            if(OpenableColumns.DISPLAY_NAME.equals(columns[i]))row[i]="Folio.apk";
            if(OpenableColumns.SIZE.equals(columns[i]))row[i]=file.length();
        }
        cursor.addRow(row);return cursor;
    }
    @Override public String getType(Uri uri){try{file(uri);return MIME;}catch(FileNotFoundException ex){return null;}}
    @Override public Uri insert(Uri uri,ContentValues value){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues value,String selection,String[] args){throw new UnsupportedOperationException();}
}
