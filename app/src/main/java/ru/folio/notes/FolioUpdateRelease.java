package ru.folio.notes;

import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

final class FolioUpdateRelease {
    final String tag,notes;
    final FolioUpdatePolicy.Version version;
    final Asset apk,checksum;
    static final class Asset{
        final String name,sha;final URI uri;final long size;
        Asset(JSONObject data,String tag,long max)throws Exception{
            name=data.getString("name");Object rawSize=data.get("size");
            if(!(rawSize instanceof Number))throw new IOException("Некорректный размер релиза");
            size=((Number)rawSize).longValue();
            if(((Number)rawSize).doubleValue()!=size||size<=0||size>max||!"uploaded".equals(data.getString("state")))throw new IOException("Некорректный файл релиза");
            URI expected=FolioUpdatePolicy.assetUri(tag,name);
            uri=new URI(data.getString("browser_download_url"));
            if(!expected.equals(uri))throw new IOException("Некорректный адрес файла релиза");
            Object digest=data.opt("digest");
            if(digest==null||digest==JSONObject.NULL)sha=null;
            else{
                if(!(digest instanceof String)||((String)digest).isEmpty())throw new IOException("Некорректная контрольная сумма GitHub");
                sha=FolioUpdatePolicy.digest((String)digest);
            }
        }
    }
    FolioUpdateRelease(String tag,String notes,FolioUpdatePolicy.Version version,Asset apk,Asset checksum){
        this.tag=tag;this.notes=notes;this.version=version;this.apk=apk;this.checksum=checksum;
    }
    static FolioUpdateRelease selectLatest(String json,FolioUpdatePolicy.Version installed)throws Exception{
        return select(new JSONArray().put(new JSONObject(json)).toString(),installed,false);
    }
    static FolioUpdateRelease select(String json,FolioUpdatePolicy.Version installed,boolean previews)throws Exception{
        JSONArray list=new JSONArray(json);if(list.length()>30)throw new IOException("Слишком много релизов");
        ArrayList<FolioUpdateRelease> candidates=new ArrayList<>();
        for(int i=0;i<list.length();i++){
            JSONObject row=list.getJSONObject(i);
            Object draft=row.get("draft"),preview=row.get("prerelease");
            if(!(draft instanceof Boolean)||!(preview instanceof Boolean))throw new IOException("Некорректные флаги релиза");
            if((Boolean)draft)continue;
            String tag=row.getString("tag_name");
            FolioUpdatePolicy.Version version=FolioUpdatePolicy.Version.parse(tag);
            if(version==null||version.prerelease()!=(Boolean)preview||!FolioUpdatePolicy.newer(installed,version,previews))continue;
            JSONArray assets=row.getJSONArray("assets");if(assets.length()>128)throw new IOException("Слишком много файлов релиза");
            Asset apk=null;JSONObject sidecar=null;
            for(int j=0;j<assets.length();j++){
                JSONObject entry=assets.getJSONObject(j);String name=entry.getString("name");
                if(name.equals(FolioUpdatePolicy.apkName(version))||name.equals("Folio.apk")){
                    if(apk!=null)throw new IOException("Релиз содержит неоднозначные APK");
                    apk=new Asset(entry,tag,FolioUpdatePolicy.MAX_APK);
                }
            }
            if(apk==null)continue; // e.g. iOS-only release
            for(int j=0;j<assets.length();j++){
                JSONObject entry=assets.getJSONObject(j);
                if(entry.getString("name").equals(apk.name+".sha256")){
                    if(sidecar!=null)throw new IOException("Неоднозначная контрольная сумма");sidecar=entry;
                }
            }
            Asset checksum=sidecar==null?null:new Asset(sidecar,tag,FolioUpdatePolicy.MAX_CHECKSUM);
            String notes=row.optString("body","");if(notes.equals("null"))notes="";
            if(notes.length()>8000)notes=notes.substring(0,8000)+"…";
            candidates.add(new FolioUpdateRelease(tag,notes,version,apk,checksum));
        }
        candidates.sort((a,b)->b.version.compareTo(a.version));
        if(candidates.size()>1&&candidates.get(0).version.compareTo(candidates.get(1).version)==0)throw new IOException("Неоднозначная версия релиза");
        return candidates.isEmpty()?null:candidates.get(0);
    }
}
