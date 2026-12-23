package ru.folio.notes;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Collections;
import org.json.JSONArray;

public final class PersonalHandwritingTests {
    private static int checks;

    private static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private static Ink.Stroke path(float[][] points){
        Ink.Stroke result=new Ink.Stroke();result.width=4;result.tool="fountain";
        for(float[] p:points)result.points.add(new Ink.Pt(p[0],p[1],.4f,0,0));
        return result;
    }
    private static int field(Class<?> type,Object object,String name)throws Exception{
        Field field=type.getDeclaredField(name);field.setAccessible(true);return field.getInt(object);
    }
    private static boolean boolField(Class<?> type,Object object,String name)throws Exception{
        Field field=type.getDeclaredField(name);field.setAccessible(true);return field.getBoolean(object);
    }
    private static Object glyph(ArrayList<Ink.Stroke> paths,float baseline)throws Exception{
        Class<?> type=Class.forName("ru.folio.notes.PersonalHandwriting$Glyph");
        Constructor<?> constructor=type.getDeclaredConstructor(int.class,ArrayList.class,float.class);
        constructor.setAccessible(true);return constructor.newInstance((int)'й',paths,baseline);
    }

    public static void main(String[] args)throws Exception{
        ArrayList<Ink.Stroke> bodyThenBreve=new ArrayList<>();
        bodyThenBreve.add(path(new float[][]{{10,100},{15,88},{22,100},{30,100}}));
        bodyThenBreve.add(path(new float[][]{{17,67},{20,63},{24,67}}));
        Object glyph=glyph(bodyThenBreve,100);
        Class<?> type=glyph.getClass();
        check(field(type,glyph,"entryPath")==0,"entry uses the baseline body, not the breve");
        check(field(type,glyph,"exitPath")==0,"exit uses the baseline body even when a diacritic was drawn last");
        check(boolField(type,glyph,"entryReady")&&boolField(type,glyph,"exitReady"),"multi-stroke cursive glyph remains joinable");

        ArrayList<Ink.Stroke> separateEntryAndExit=new ArrayList<>();
        separateEntryAndExit.add(path(new float[][]{{5,100},{10,92},{14,83}}));
        separateEntryAndExit.add(path(new float[][]{{24,83},{28,92},{34,100}}));
        Object split=glyph(separateEntryAndExit,100);
        check(field(type,split,"entryPath")==0&&field(type,split,"exitPath")==1,"entry and exit can belong to different body strokes");

        float learned=PersonalHandwriting.letterGapSample(116,100,5,20);
        check(Math.abs(learned-4)<.001f,"word samples learn natural inter-letter spacing");
        float tight=PersonalHandwriting.letterGapSample(80,100,5,20);
        check(Math.abs(tight+2.4f)<.001f,"tight spacing is bounded before it can fold letters over each other");
        check(Float.isNaN(PersonalHandwriting.letterGapSample(300,100,3,20)),"implausible word-width observations are ignored");
        check(Float.isNaN(PersonalHandwriting.letterGapSample(90,80,2,20)),"a two-letter word cannot destabilize spacing calibration");
        PersonalHandwriting.TempoSample tempo=PersonalHandwriting.tempoSample(new JSONArray("[{points:[0,0,0.5,0,0,20,0,0.6,0,0],pointTimesMs:[0,250]},{points:[20,0,0.5,0,0,40,0,0.6,0,0],pointTimesMs:[350,600]}]"),20);
        check(tempo!=null&&Math.abs(tempo.xHeightsPerSecond-4)<.001f&&tempo.penUpPauseMs==100,"timed samples estimate normalized writing speed and pen-up pause");
        PersonalHandwriting.TempoSample one=PersonalHandwriting.tempoSample(new JSONArray("[{points:[0,0,1,0,0,20,0,1,0,0],pointTimesMs:[0,250]}]"),20);
        check(one!=null&&one.penUpPauseMs==-1,"one stroke cannot establish a pen-up pause");
        check(PersonalHandwriting.tempoSample(new JSONArray("[{points:[0,0,1,0,0,20,0,1,0,0],pointTimesMs:[-1,250]}]"),20)==null,"negative first time is rejected");
        check(PersonalHandwriting.tempoSample(new JSONArray("[{points:[0,0,1,0,0,20,0,1,0,0],pointTimesMs:[0.5,250]}]"),20)==null,"fractional timestamps are not truncated");
        check(PersonalHandwriting.tempoSample(new JSONArray("[{points:[0,0,1,0,0,20,0,1,0,0]}]"),20)==null,"untimed legacy samples remain usable without fabricating a speed profile");
        check(AgentTextCheck.exact("Увеличивается.","увеличивается"),"transcription ignores case and punctuation");
        check(!AgentTextCheck.exact("увеличивается","увюличивается"),"transcription detects е/ю substitution");
        check(AgentTextCheck.readable("Сегодня хорошая погода","Сегодня хорошая погода",99),"high-confidence matching OCR is readable");
        check(!AgentTextCheck.readable("Сегодня хорошая погода","Сегодня хорошая погода",20),"low OCR confidence requests visual review");
        check(AgentTextCheck.sizeMatches(20.9f,22f)&&!AgentTextCheck.sizeMatches(48f,22f),"word height is checked against the requested size");
        HashMap<Integer,ArrayList<PersonalHandwriting.Glyph>> realMap=new HashMap<>();ArrayList<Ink.Stroke> sample=new ArrayList<>();sample.add(path(new float[][]{{0,100},{4,90},{8,100}}));realMap.put((int)'П',new ArrayList<>(Collections.singletonList(new PersonalHandwriting.Glyph('П',sample,100))));
        PersonalHandwriting.Model fallback=new PersonalHandwriting.Model(realMap,12,1.2f,0,1,0,90,0,.14f,.72f,3.2f,new LinkedHashMap<>());
        String all="Привет, ёж! ABC abc 0123456789; {} "+HandwritingTraining.MATH_SYMBOLS;
        PersonalHandwriting.Result rendered=fallback.layout(all,0,120,18,4000,0xff203040);
        check(rendered.complete()&&rendered.usesSynthetic(),"temporary template output is explicitly marked synthetic");
        check(fallback.generatedHistory.isEmpty(),"a layout preview does not claim that temporary glyphs were saved");
        check(fallback.summary().contains("временные шаблоны не считаются образцами"),"real coverage is not inflated by fallback glyphs");
        check(fallback.missingFor("е\u0308").isEmpty(),"canonical decomposed ё is recognized");
        check(!rendered.generatedGlyphs.containsKey((int)'П')&&rendered.generatedGlyphs.containsKey((int)'р'),"real user glyphs win while missing letters are marked synthetic");
        check(fallback.missingFor(all).isEmpty(),"all common prose and math glyphs have a defined fallback");
        boolean rounded=false;for(Ink.Stroke stroke:rendered.strokes)if(stroke.points.size()>5){rounded=true;break;}check(rounded,"synthetic line art is rounded and resampled into editable ink");
        PersonalHandwriting.Glyph cursiveA=fallback.glyphFor('а'),cursiveO=fallback.glyphFor('о'),cursiveU=fallback.glyphFor('у');
        check(cursiveA!=null&&cursiveA.entryReady&&cursiveA.exitReady&&cursiveA.paths.size()==1,"synthesized lowercase a is a joinable single cursive path");
        check(cursiveO!=null&&cursiveO.entryReady&&cursiveO.exitReady&&cursiveO.paths.get(0).points.size()>12,"synthesized lowercase o is rounded and has baseline joins");
        float lowestU=-Float.MAX_VALUE;for(Ink.Pt point:cursiveU.paths.get(0).points)lowestU=Math.max(lowestU,point.y);check(lowestU>cursiveU.baseline+2,"lowercase u has a soft rounded descender rather than a sharp detached stem");
        realMap.put((int)'р',new ArrayList<>(Collections.singletonList(new PersonalHandwriting.Glyph('р',sample,100))));LinkedHashMap<Integer,Integer> oldFlags=new LinkedHashMap<>();oldFlags.put((int)'р',-1);PersonalHandwriting.Model refreshed=new PersonalHandwriting.Model(realMap,12,1.2f,0,2,0,90,0,.14f,.72f,3.2f,oldFlags);PersonalHandwriting.Result replaced=refreshed.layout("р",0,120,18,300,0xff203040);
        check(replaced.complete()&&!replaced.generatedGlyphs.containsKey((int)'р'),"a newly learned real glyph automatically replaces its synthetic template");
        check(!refreshed.empty(),"a single uppercase training sample still calibrates fallback size");
        check(!SyntheticGlyphCatalog.supports(0x1f9e1),"unsupported emoji is rejected explicitly instead of silently changed to another glyph");
        check(!SyntheticGlyphCatalog.supports(0x1e0a),"unsupported combining dot must not silently become plain D");
        System.out.println("PASS "+checks+" personal-handwriting geometry checks");
    }
}
