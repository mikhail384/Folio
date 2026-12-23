package ru.folio.notes;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;

/** Exercises both ChatGPT output modes on throwaway pages, never a user's notebook. */
public final class ChatGPTCanvasOutputDeviceTests extends Instrumentation {
    private MainActivity activity;
    private ChatGPTStudio.Window window;
    private SharedPreferences oldPrefs;
    private Ink.Doc oldDoc;
    private NotesView oldCanvas;
    private GestureActions oldActions;
    private String oldTab;
    private byte[] oldGeneratedFile;
    private boolean hadGeneratedFile;
    private int checks;

    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private void main(Runnable action)throws Exception{
        Throwable[] error={null};runOnMainSync(()->{try{action.run();}catch(Throwable thrown){error[0]=thrown;}});
        if(error[0]!=null)throw new RuntimeException(error[0]);
    }
    private Ink.Doc page()throws Exception{
        final Ink.Doc[] created={null};main(()->{created[0]=new Ink.Doc();created[0].title="ChatGPT output QA";created[0].page().infinite=false;created[0].page().width=1200;created[0].page().height=1000;activity.open(created[0]);});
        waitForIdleSync();return created[0];
    }
    private void prepareReply(Ink.Doc doc,boolean personal)throws Exception{
        main(()->{window.pendingDocument=doc.id;window.pendingPage=doc.page().id;window.pendingCanvasOutput=true;window.pendingPersonalOutput=personal;window.activeReply=window.addBubble("assistant","",null);window.sending=true;});
    }
    private PersonalHandwriting.Model sampleModel(){
        HashMap<Integer,ArrayList<PersonalHandwriting.Glyph>> map=new HashMap<>();Ink.Stroke path=new Ink.Stroke();path.tool="fountain";path.width=2.4f;
        path.points.add(new Ink.Pt(0,20,.4f,0,0));path.points.add(new Ink.Pt(6,10,.5f,0,0));path.points.add(new Ink.Pt(12,20,.4f,0,0));map.put((int)'п',new ArrayList<>(Collections.singletonList(new PersonalHandwriting.Glyph('п',new ArrayList<>(Collections.singletonList(path)),20))));
        return new PersonalHandwriting.Model(map,20,1,0,1,0,90,0,.12f,.55f,2.4f,new LinkedHashMap<>());
    }
    private void checkGeneratedMetadata(PersonalHandwriting.Model model,PersonalHandwriting.Result result)throws Exception{
        File temporary=new File(activity.getCacheDir(),"folio-generated-glyph-qa");if(temporary.exists())delete(temporary);temporary.mkdirs();
        Context isolated=new ContextWrapper(activity){@Override public File getFilesDir(){return temporary;}};
        PersonalHandwriting.persistGenerated(isolated,model,result.generatedGlyphs);
        LinkedHashMap<Integer,Integer> tags=PersonalHandwriting.loadGenerated(isolated);
        check(tags.containsKey((int)'р')&&tags.get((int)'р')==(int)'р',"synthetic character is recorded with its source glyph");
        File sidecar=new File(temporary,"ai-generated-glyphs.json");String json=new String(Files.readAllBytes(sidecar.toPath()),java.nio.charset.StandardCharsets.UTF_8);
        check(json.contains("folio-generated-glyphs-v1")&&json.contains("\"source\":\"synthetic\"")&&json.contains("generator_version"),"sidecar is versioned and explicitly labels synthetic symbols");
        HashMap<Integer,ArrayList<PersonalHandwriting.Glyph>> learned=new HashMap<>(model.glyphs);learned.put((int)'р',new ArrayList<>(Collections.singletonList(model.glyphs.get((int)'п').get(0))));
        PersonalHandwriting.Model withReal=new PersonalHandwriting.Model(learned,20,1,0,2,0,90,0,.12f,.55f,2.4f,new LinkedHashMap<>());
        PersonalHandwriting.persistGenerated(isolated,withReal,Collections.singletonMap((int)'р',(int)'р'));
        check(!PersonalHandwriting.loadGenerated(isolated).containsKey((int)'р'),"real sample removes the synthetic mark on the next profile refresh");
        delete(temporary);
    }
    private static void delete(File target){File[] children=target.listFiles();if(children!=null)for(File child:children)delete(child);target.delete();}

    @Override public void onCreate(Bundle state){super.onCreate(state);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();String failure=null;
        try{
            activity=(MainActivity)startActivitySync(new android.content.Intent(getTargetContext(),MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            for(int i=0;i<100&&(!activity.ready||activity.launch!=null);i++)SystemClock.sleep(40);
            check(activity.ready,"Folio activity becomes ready");
            File generated=new File(activity.getFilesDir(),"ai-generated-glyphs.json");hadGeneratedFile=generated.isFile();if(hadGeneratedFile)oldGeneratedFile=Files.readAllBytes(generated.toPath());
            main(()->{if(activity.launch!=null)activity.launch.closeNow(false);oldPrefs=activity.prefs;oldDoc=activity.current;oldCanvas=activity.canvas;oldActions=activity.actions;oldTab=activity.toolsTab;activity.prefs=activity.getSharedPreferences("folio-chatgpt-output-qa",0);activity.prefs.edit().clear().putBoolean(Onboarding.SEEN,true).putBoolean("backup_auto",false).commit();activity.actions=new GestureActions(activity);activity.toolsTab="ink";activity.current=new Ink.Doc();activity.current.title="ChatGPT output QA";activity.current.page().infinite=false;activity.canvas=null;activity.buildEditor();});
            main(()->window=new ChatGPTStudio.Window(activity));

            Ink.Doc standard=page();prepareReply(standard,false);
            main(()->{activity.prefs.edit().putBoolean("chatgpt_canvas_output",false).putBoolean("chatgpt_personal_handwriting",true).commit();window.finishReply("Точный ответ Folio",null);});waitForIdleSync();
            check(standard.page().strokes.size()==1&&"text".equals(standard.page().strokes.get(0).tool)&&"Точный ответ Folio".equals(standard.page().strokes.get(0).text),"canvas response uses Folio's editable standard text tool when the captured personal toggle is off");

            Ink.Doc personal=page();window.handwritingModel=sampleModel();window.handwritingLoading=false;String handwritingText="привет\n2+2 = 4 {x}";
            PersonalHandwriting.Result expected=window.handwritingModel.layout(handwritingText,24,80,26,1080,0xff263653);
            check(expected.complete()&&expected.generatedGlyphs.containsKey((int)'р')&&!expected.generatedGlyphs.containsKey((int)'п'),"real sample stays in use while missing letters and formula symbols get marked fallbacks");
            checkGeneratedMetadata(window.handwritingModel,expected);prepareReply(personal,true);
            main(()->{activity.prefs.edit().putBoolean("chatgpt_canvas_output",false).putBoolean("chatgpt_personal_handwriting",false).commit();window.finishReply(handwritingText,null);});waitForIdleSync();
            check(!personal.page().strokes.isEmpty()&&personal.page().strokes.stream().allMatch(stroke->!"text".equals(stroke.tool)),"captured personal-writing mode inserts vector ink even if toggles change before the reply arrives");
            check(window.canvasWriteNotice.contains("сгенерировано знаков")&&window.canvasWriteNotice.contains("отмечены в профиле"),"user is told that fallback characters were generated and tagged");

            Ink.Doc chatOnly=page();main(()->{window.pendingDocument=chatOnly.id;window.pendingPage=chatOnly.page().id;window.pendingCanvasOutput=false;window.pendingPersonalOutput=false;window.activeReply=window.addBubble("assistant","",null);window.sending=true;activity.prefs.edit().putBoolean("chatgpt_canvas_output",true).commit();window.finishReply("Оставить только в чате",null);});waitForIdleSync();
            check(chatOnly.page().strokes.isEmpty(),"a reply sent with canvas output off stays in chat if the toggle is changed while it is running");
        }catch(Throwable error){java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));failure=trace.toString();}
        finally{
            if(activity!=null&&oldPrefs!=null)try{
                activity.store.io.submit(()->{}).get();
                File generated=new File(activity.getFilesDir(),"ai-generated-glyphs.json");if(hadGeneratedFile)Files.write(generated.toPath(),oldGeneratedFile);else generated.delete();
                main(()->{if(window!=null&&window.sheet.isShowing())window.sheet.dismiss();activity.ui.removeCallbacks(activity.periodicSave);activity.ui.removeCallbacks(activity.backupLater);activity.prefs=oldPrefs;activity.current=oldDoc;activity.canvas=oldCanvas;activity.actions=oldActions;activity.toolsTab=oldTab;if(oldDoc==null){activity.canvas=null;activity.library();}else activity.buildEditor();activity.deleteSharedPreferences("folio-chatgpt-output-qa");});
            }catch(Exception cleanup){failure="cleanup: "+cleanup;}
        }
        result.putString("stream",(failure==null?"PASS ":"FAIL ")+checks+" ChatGPT output snapshot, standard Folio text, personal vector handwriting, synthetic tags and real-sample replacement checks\n"+(failure==null?"":failure));finish(failure==null?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
