package ru.folio.notes;
import org.json.*; import java.util.*; public class CalibrationEvidenceHarness {
static int checks=0;
static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
static JSONObject ink(Object first,Object last){return new JSONObject().put("points",new JSONArray().put(0).put(0).put(1).put(0).put(0).put(20).put(0).put(1).put(0).put(0)).put("pointTimesMs",new JSONArray().put(first).put(last));}
static PersonalHandwriting.TempoSample tempo(Object first,Object last)throws Exception{return PersonalHandwriting.tempoSample(new JSONArray().put(ink(first,last)),20);}
public static void main(String[] args)throws Exception{
check(tempo(0,250)!=null,"valid integer timestamps");
check(tempo(0,250).penUpPauseMs==-1,"unobserved pen-up pause must not be invented");
check(tempo(0L,250L)!=null,"long values allowed");
check(tempo(0.0,250.0)!=null,"integral double allowed");
check(tempo(-1,250)==null,"negative first");
check(tempo(0.5,250)==null,"fractional first");
check(tempo(0,250.5)==null,"fractional last");
check(tempo("0",250)==null,"numeric string not silently coerced");
check(tempo(Double.NaN,250)==null,"nan rejected");
check(tempo(Double.POSITIVE_INFINITY,250)==null,"infinity rejected");
check(tempo(600001,600002)==null,"upper bound includes first point");
check(tempo(250,0)==null,"backwards time");
check(tempo(0,0)==null,"zero duration");
PersonalHandwriting.TempoSample two=PersonalHandwriting.tempoSample(new JSONArray().put(ink(0,250)).put(ink(350,600)),20);
check(two!=null&&two.penUpPauseMs==100&&Math.abs(two.xHeightsPerSecond-4)<.001f,"real measured pen-up pause preserved");
PersonalHandwriting.TempoSample longGap=PersonalHandwriting.tempoSample(new JSONArray().put(ink(0,250)).put(ink(3000,3250)),20);
check(longGap!=null&&longGap.penUpPauseMs==-1,"long inactivity not reported as measured normal pause");
HashMap<Integer,ArrayList<PersonalHandwriting.Glyph>> map=new HashMap<>();
ArrayList<Ink.Stroke> paths=new ArrayList<>();Ink.Stroke s=new Ink.Stroke();s.width=2;s.points.add(new Ink.Pt(0,0,1,0,0));s.points.add(new Ink.Pt(3,10,1,0,0));paths.add(s);
map.put((int)'П',new ArrayList<>(Collections.singletonList(new PersonalHandwriting.Glyph('П',paths,10))));
PersonalHandwriting.Model model=new PersonalHandwriting.Model(map,12,1,0,1,0,-1,0);
check(model.glyphFor('а')!=null,"generic temporary glyph exists");
check(model.generatedHistory.isEmpty(),"mere lookup does not claim saved glyph");
check(model.missingFor("е\u0308").isEmpty(),"decomposed canonical label handled");
check(!SyntheticGlyphCatalog.supports(0x1e0a),"unsupported combining dot must be rejected");
check(SyntheticGlyphCatalog.supports(0x00c9),"supported acute accent still accepted");
check(!SyntheticGlyphCatalog.supports(0x1f9e1),"unsupported emoji explicitly rejected");
PersonalHandwriting.Result only=model.layout("П",0,100,18,200,0xff000000);
check(only.complete()&&!only.usesSynthetic(),"actual glyph is distinguished");
PersonalHandwriting.Result temporary=model.layout("а",0,100,18,200,0xff000000);
check(temporary.complete()&&temporary.usesSynthetic(),"temporary glyph explicitly labelled");
check(model.generatedHistory.isEmpty(),"preview does not mutate persisted history");
check(model.summary().contains("временные шаблоны не считаются образцами"),"summary separates real evidence");
PersonalHandwriting.Result failed=model.layout("а\uD83E\uDDE1",0,100,18,200,0xff000000);
check(!failed.complete()&&failed.generatedGlyphs.isEmpty()&&!failed.usesSynthetic(),"unsupported text cannot report successful temporary ink");
System.out.println("PASS "+checks+" synthetic calibration-evidence checks (actual patched Java + actual template catalog; minimal non-Android stubs)");
}}