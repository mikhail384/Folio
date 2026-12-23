package ru.folio.notes;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** User-visible updater. Automatic activity is limited to opt-in metadata checks. */
final class FolioUpdates {
    static final String AUTO="folio_update_auto", PREVIEW="folio_update_preview", LAST="folio_update_last_check";
    private static final IOException UPDATE_MEMORY_FAILURE=new IOException("Недостаточно памяти для проверки обновления");
    private final MainActivity a;
    private final FolioUpdateTransport transport=new FolioUpdateTransport();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final String installedName;
    private final FolioUpdatePolicy.Version installed;
    private FolioUpdateRelease release;
    private File readyFile;
    private String readyHash;
    private long readyCode;
    private FolioUpdatePolicy.Cancel job;
    private boolean automaticJob,installing,checkingInstall,handedOff;
    private long installEpoch;
    private volatile boolean closed;
    private volatile File pendingPublished;
    private String status="Проверка ещё не выполнялась";
    private Studio.Sheet sheet;
    private TextView detail,notes,check,action,cancel;
    private final Runnable idleAutoCheck=()->attemptAutomatic();

    FolioUpdates(MainActivity activity){
        a=activity;
        String version="";
        try{version=activity.getPackageManager().getPackageInfo(activity.getPackageName(),0).versionName;}catch(Exception ignored){}
        installedName=version==null?"":version;installed=FolioUpdatePolicy.Version.parse(installedName);
        // Old verified APKs may still be open by the system installer; cleanup only expired files.
        worker.execute(()->{
            File folder=FolioUpdateProvider.directory(a.getApplicationContext());File[] files=folder.listFiles();
            if(files!=null)for(File file:files)if(file.isFile()&&(FolioUpdateProvider.readyName(file.getName())||file.getName().matches("[0-9a-f]{32}\\.(?:part|pending\\.apk)"))&&System.currentTimeMillis()-file.lastModified()>2*24*60*60*1000L)file.delete();
        });
        if(a.prefs.getLong(LAST,0)>0)status="Ранее проверялось · нажмите для точной проверки";
    }
    boolean previews(){return a.prefs.getBoolean(PREVIEW,installed!=null&&installed.prerelease());}
    boolean automatic(){return a.prefs.getBoolean(AUTO,false);}
    String summary(){return release!=null?"Доступна "+release.version.name():status;}
    void onResume(){
        if(closed)return;
        refresh();
        a.ui.removeCallbacks(idleAutoCheck);
        if(automatic()&&FolioUpdatePolicy.due(System.currentTimeMillis(),a.prefs.getLong(LAST,0)))a.ui.postDelayed(idleAutoCheck,2500);
    }
    private void attemptAutomatic(){
        if(closed||!a.resumed||!automatic()||!FolioUpdatePolicy.due(System.currentTimeMillis(),a.prefs.getLong(LAST,0)))return;
        if(!a.ready||a.canvas!=null&&(a.canvas.penId!=-1||a.canvas.draft!=null||a.canvas.gestureBefore!=null||a.canvas.moving)){
            a.ui.postDelayed(idleAutoCheck,2500);return;
        }
        check(true);
    }
    void onPause(){a.ui.removeCallbacks(idleAutoCheck);if(checkingInstall||installing)cancelInstallation();}
    void show(){
        if(closed||a.isFinishing()||a.isDestroyed())return;
        if(sheet!=null&&sheet.isShowing())return;
        LinearLayout box=a.column();box.addView(a.text("Установлено: "+(installedName.isEmpty()?"не удалось определить":installedName),14,Studio.TEXT,true));
        TextView source=a.text("Источник: GitHub · "+FolioUpdatePolicy.REPO+"\nОбновление устанавливается только после вашего подтверждения Android.",12,Studio.MUTED,false);
        CompactInspector.gap(a,box,8);box.addView(source);CompactInspector.gap(a,box,12);
        LinearLayout autoRow=Studio.row(a,"settings","Автопроверка обновлений","Не чаще одного раза в сутки при открытии",null);
        Studio.Toggle auto=new Studio.Toggle(a,automatic(),on->{
            a.prefs.edit().putBoolean(AUTO,on).apply();
            if(on&&FolioUpdatePolicy.due(System.currentTimeMillis(),a.prefs.getLong(LAST,0)))check(true);
            else if(!on){a.ui.removeCallbacks(idleAutoCheck);if(automaticJob)cancel();}
        });auto.setContentDescription("Автопроверка обновлений");autoRow.addView(auto,new LinearLayout.LayoutParams(a.dp(50),a.dp(48)));Studio.addCard(a,box,autoRow);
        LinearLayout previewRow=Studio.row(a,"star","Предварительные версии","Preview: могут содержать незавершённые функции",null);
        Studio.Toggle preview=new Studio.Toggle(a,previews(),on->{
            a.prefs.edit().putBoolean(PREVIEW,on).apply();cancel();release=null;dropReady();status="Канал изменён. Проверьте обновления";refresh();
        });preview.setContentDescription("Предварительные версии");previewRow.addView(preview,new LinearLayout.LayoutParams(a.dp(50),a.dp(48)));Studio.addCard(a,box,previewRow);
        CompactInspector.gap(a,box,12);detail=a.text("",13,Studio.TEXT,true);box.addView(detail);
        notes=a.text("",12,Studio.MUTED,false);notes.setTextIsSelectable(true);notes.setAutoLinkMask(0);notes.setLinksClickable(false);CompactInspector.gap(a,box,8);box.addView(notes);
        CompactInspector.gap(a,box,12);
        check=Studio.button(a,"Проверить обновления",false,()->check(false));box.addView(check,new LinearLayout.LayoutParams(-1,a.dp(48)));
        action=Studio.button(a,"Скачать обновление",true,()->{if(readyFile!=null)prepareInstall();else download();});box.addView(action,new LinearLayout.LayoutParams(-1,a.dp(48)));
        cancel=Studio.button(a,"Отменить операцию",false,this::cancel);box.addView(cancel,new LinearLayout.LayoutParams(-1,a.dp(48)));
        sheet=new Studio.Builder(a).setTitle("Обновления Folio").setView(box).setPositiveButton("Закрыть",null).show();
        sheet.setOnDismissListener(dialog->{cancelInstallation();sheet=null;detail=null;notes=null;check=null;action=null;cancel=null;});
        refresh();
    }
    private void refresh(){
        if(detail==null)return;
        detail.setText(status);
        notes.setText(release==null?"":release.version.name()+" · "+(release.version.prerelease()?"Preview":"Стабильная")+
                "\n"+String.format(Locale.ROOT,"%.1f МБ",release.apk.size/1048576.0)+"\n\n"+release.notes);
        boolean busy=job!=null||installing;
        check.setEnabled(!busy);check.setAlpha(busy?.45f:1f);
        action.setEnabled(!busy&&release!=null);action.setAlpha(action.isEnabled()?1f:.45f);
        action.setText(readyFile==null?"Скачать и проверить APK":"Установить обновление");
        cancel.setEnabled(installing||job!=null&&!job.cancelled());cancel.setAlpha(cancel.isEnabled()?1f:.45f);
    }
    private FolioUpdatePolicy.Cancel begin(boolean auto,String message){
        if(closed||job!=null||installing)return null;
        job=new FolioUpdatePolicy.Cancel();automaticJob=auto;status=message;refresh();return job;
    }
    private boolean complete(FolioUpdatePolicy.Cancel operation){
        if(closed||job!=operation)return false;
        job=null;automaticJob=false;checkingInstall=false;return true;
    }
    private void cancelInstallation(){installEpoch++;if(checkingInstall&&job!=null)job.cancel();installing=false;}
    private void cancel(){
        boolean waiting=installing;cancelInstallation();
        if(job!=null){job.cancel();status="Отменяем операцию…";}
        else if(waiting)status="Установка отменена";
        refresh();
    }
    private boolean installSheetActive(){return !closed&&a.resumed&&sheet!=null&&sheet.isShowing()&&!sheet.leaving;}
    private boolean penBusy(){return a.canvas!=null&&(a.canvas.penId!=-1||a.canvas.draft!=null||a.canvas.gestureBefore!=null||a.canvas.moving);}
    private boolean blockedByLiveWork(){
        String reason=FolioUpdatePolicy.installBlock(penBusy(),a.audio!=null&&a.audio.recorder!=null,a.handwritingSetup!=null||a.setupOpen);
        if(reason==null)return false;
        status=reason;refresh();return true;
    }

    private void error(FolioUpdatePolicy.Cancel operation,Exception failure){
        a.ui.post(()->{if(!complete(operation))return;status=operation.cancelled()?"Отменено":safeMessage(failure);refresh();});
    }
    private static String safeMessage(Exception error){
        // Do not surface signed asset URLs (query credentials) or internal paths.
        if(error instanceof InterruptedIOException)return "Операция прервана или истекло время ожидания";
        if(error instanceof java.net.UnknownHostException||error instanceof java.net.ConnectException||error instanceof javax.net.ssl.SSLException)return "Не удалось безопасно подключиться к GitHub";
        String message=error.getMessage();
        if(message!=null&&!message.isEmpty()&&message.length()<200&&message.matches("[А-Яа-яЁё A-Z0-9a-z:.,·()…-]+")&&!message.contains("http"))return message;
        return "Не удалось проверить обновление. Повторите позже";
    }
    void check(boolean auto){
        if(installed==null){status="Не удалось определить версию Folio";refresh();return;}
        FolioUpdatePolicy.Cancel operation=begin(auto,"Проверяем GitHub…");if(operation==null)return;
        final boolean channel=previews();a.prefs.edit().putLong(LAST,System.currentTimeMillis()).apply();
        worker.execute(()->{
            try{
                FolioUpdateRelease selected=null;
                try{
                    String json=transport.text(channel?FolioUpdatePolicy.RELEASES:FolioUpdatePolicy.STABLE,false,-1,FolioUpdatePolicy.MAX_JSON,null,operation);
                    selected=channel?FolioUpdateRelease.select(json,installed,true):FolioUpdateRelease.selectLatest(json,installed);
                }catch(FolioUpdateTransport.NoStableRelease none){if(channel)throw none;}
                FolioUpdateRelease result=selected;
                a.ui.post(()->{
                    if(!complete(operation))return;
                    if(operation.cancelled()||previews()!=channel){status="Отменено";refresh();return;}
                    if(release==null||result==null||!release.tag.equals(result.tag)||!release.apk.uri.equals(result.apk.uri)||!Objects.equals(release.apk.sha,result.apk.sha)||release.apk.size!=result.apk.size||
                            !Objects.equals(release.checksum==null?null:release.checksum.sha,result.checksum==null?null:result.checksum.sha)||
                            (release.checksum==null)!=(result.checksum==null)||
                            release.checksum!=null&&result.checksum!=null&&release.checksum.size!=result.checksum.size)dropReady();
                    release=result;status=result==null?(channel?"Новых версий выбранного канала нет":"Новых стабильных версий не найдено"):"Доступно обновление "+result.version.name();
                    if(auto&&result!=null&&a.resumed&&!a.isFinishing()&&!a.isDestroyed())a.toast(status);
                    refresh();
                });
            }catch(Exception failure){error(operation,failure);}
            catch(OutOfMemoryError exhausted){error(operation,UPDATE_MEMORY_FAILURE);}
        });
    }
    private void download(){
        if(release==null)return;
        FolioUpdatePolicy.Cancel operation=begin(false,"Проверяем контрольные суммы…");if(operation==null)return;
        FolioUpdateRelease target=release;dropReady();
        worker.execute(()->{
            File part=null,pendingApk=null,verified=null;boolean success=false;
            try{
                String companion=null;FolioUpdateRelease.Asset side=target.checksum;
                if(side!=null){
                    String text=transport.text(side.uri,true,side.size,FolioUpdatePolicy.MAX_CHECKSUM,side.sha,operation);
                    companion=FolioUpdatePolicy.checksum(text,target.apk.name);
                }
                String expected=FolioUpdatePolicy.reconcile(target.apk.sha,companion);
                File directory=FolioUpdateProvider.directory(a.getApplicationContext());
                if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Нет каталога для обновления");
                if(directory.getUsableSpace()<target.apk.size+16L*1024*1024)throw new IOException("Недостаточно места для обновления");
                String token=UUID.randomUUID().toString().replace("-","");
                part=new File(directory,token+".part");
                pendingApk=new File(directory,token+".pending.apk");
                verified=new File(directory,token+".apk");
                final long[] last={0};
                String downloaded;
                try(FileOutputStream output=new FileOutputStream(part)){
                    downloaded=transport.transfer(target.apk.uri,true,target.apk.size,FolioUpdatePolicy.MAX_APK,expected,operation,(count,total)->{
                        long now=SystemClock.elapsedRealtime();
                        if(now-last[0]>=250){last[0]=now;a.ui.post(()->{if(job==operation&&!closed&&!operation.cancelled()){status="Загрузка APK: "+(count*100/total)+"%";refresh();}});}
                    },output);
                    output.getFD().sync();
                }
                operation.check();
                if(!part.renameTo(pendingApk))throw new IOException("Не удалось подготовить APK");
                long code=FolioUpdateArchive.verify(a.getApplicationContext(),pendingApk,target);
                operation.check();
                if(!pendingApk.renameTo(verified))throw new IOException("Не удалось сохранить проверенный APK");
                File completed=verified;String computed=downloaded;
                pendingPublished=completed;
                if(closed||operation.cancelled()){pendingPublished=null;throw new InterruptedIOException("Отменено");}
                success=true;
                a.ui.post(()->{
                    if(pendingPublished==completed)pendingPublished=null;
                    if(!complete(operation)){completed.delete();return;}
                    if(operation.cancelled()||release!=target){completed.delete();status="Отменено";refresh();return;}
                    readyFile=completed;readyHash=computed;readyCode=code;handedOff=false;
                    status="APK проверен: подпись, версия и SHA-256";
                    refresh();
                });
            }catch(Exception failure){error(operation,failure);}
            catch(OutOfMemoryError exhausted){error(operation,UPDATE_MEMORY_FAILURE);}
            finally{if(part!=null)part.delete();if(pendingApk!=null)pendingApk.delete();if(!success&&verified!=null)verified.delete();}
        });
    }
    private void prepareInstall(){
        if(readyFile==null||release==null||!installSheetActive()||blockedByLiveWork())return;
        if(!a.getPackageManager().canRequestPackageInstalls()){
            status="Разрешите установку Folio в системных настройках и вернитесь к кнопке установки";refresh();
            try{a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}
            catch(ActivityNotFoundException|SecurityException ex){status="Системная настройка установки недоступна";refresh();}
            return;
        }
        FolioUpdatePolicy.Cancel operation=begin(false,"Повторно проверяем APK…");if(operation==null)return;
        checkingInstall=true;long epoch=++installEpoch;
        FolioUpdateRelease target=release;File file=readyFile;String hash=readyHash;long code=readyCode;
        worker.execute(()->{
            try{
                // Verify again immediately before granting OS installer access.
                try(InputStream input=new FileInputStream(file)){
                    FolioUpdatePolicy.copy(input,new OutputStream(){public void write(int ignored){}public void write(byte[] b,int offset,int len){}},target.apk.size,FolioUpdatePolicy.MAX_APK,hash,operation,null,System.nanoTime()+120L*1_000_000_000L);
                }
                if(FolioUpdateArchive.verify(a.getApplicationContext(),file,target)!=code)throw new IOException("Версия APK изменилась");
                a.ui.post(()->{
                    if(!complete(operation))return;
                    if(operation.cancelled()||epoch!=installEpoch){status="Отменено";refresh();return;}
                    if(!installSheetActive()||release!=target||readyFile!=file){status="Установка не запущена";refresh();return;}
                    if(blockedByLiveWork())return;
                    // Confirm the forced snapshot and all document writes, not just the current revision.
                    installing=true;status="Сохраняем открытые тетради…";refresh();
                    try{
                        if(a.current!=null&&!a.saveNow()){installing=false;status="Не удалось сохранить тетрадь. Установка остановлена";refresh();return;}
                        Ink.Doc savedDoc=a.current;long savedTargetRevision=a.revision;
                        a.store.io.execute(()->a.ui.post(()->handoff(file,target,savedDoc,savedTargetRevision,epoch)));
                    }catch(RuntimeException|OutOfMemoryError ex){installing=false;status="Не удалось завершить сохранение";refresh();}
                });
            }catch(Exception failure){error(operation,failure);}
            catch(OutOfMemoryError exhausted){error(operation,UPDATE_MEMORY_FAILURE);}
        });
    }
    private void handoff(File file,FolioUpdateRelease target,Ink.Doc savedDoc,long savedTargetRevision,long epoch){
        if(epoch!=installEpoch)return;
        installing=false;
        if(!installSheetActive()||a.isFinishing()||a.isDestroyed()||release!=target||readyFile!=file){status="Установка не запущена";refresh();return;}
        if(blockedByLiveWork())return;
        if(!a.store.saveSafety.safe()||!a.snapshotRetryIds.isEmpty()||!a.queuedSaves.isEmpty()||
                a.current!=savedDoc||a.current!=null&&(a.revision!=savedTargetRevision||a.savedRevision!=savedTargetRevision)){
            status="Есть несохранённые тетради или ошибки записи. Сохраните их и повторите";refresh();return;
        }
        if(!a.getPackageManager().canRequestPackageInstalls()){status="Разрешение установки отозвано";refresh();return;}
        Uri uri=FolioUpdateProvider.uri(file);
        try{
            Intent install=FolioUpdateInstaller.resolve(a.getPackageManager(),uri);
            a.startActivity(install);handedOff=true;status="Подтвердите обновление в системном установщике";
        }catch(IOException|ActivityNotFoundException|SecurityException ex){status="Не удалось открыть системный установщик";}
        refresh();
    }
    private void dropReady(){
        if(readyFile!=null&&!handedOff)readyFile.delete();
        readyFile=null;readyHash=null;readyCode=0;handedOff=false;
    }
    void close(){
        closed=true;a.ui.removeCallbacks(idleAutoCheck);if(job!=null)job.cancel();worker.shutdownNow();
        File pending=pendingPublished;pendingPublished=null;if(pending!=null)pending.delete();
        if(sheet!=null&&sheet.isShowing())sheet.dismissNow();
        // Keep a file whose URI was granted to PackageInstaller until delayed cleanup.
        dropReady();
    }
}
