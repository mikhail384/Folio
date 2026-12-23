package ru.folio.notes;

import java.util.*;
/** Portable tests of actual onboarding content/navigation, without Android or user records. */
public final class OnboardingContentTests {
    private static int checks;
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
    public static void main(String[] args){
        check(OnboardingContent.count()==11,"eleven guide stages");
        check(OnboardingContent.clamp(-5)==0&&OnboardingContent.clamp(99)==10,"restored index is bounded");
        check(!OnboardingContent.valid(-1)&&!OnboardingContent.valid(11),"invalid buttons are ignored");
        Set<Integer> scenes=new HashSet<>();StringBuilder text=new StringBuilder();
        for(int i=0;i<OnboardingContent.count();i++){
            OnboardingContent.Slide slide=OnboardingContent.SLIDES[i];
            check(OnboardingContent.valid(i)&&scenes.add(slide.scene),"unique visual for every stage");
            check(!slide.title.isEmpty()&&!slide.body.isEmpty()&&!slide.hint.isEmpty(),"title body tip");
            check(OnboardingContent.counter(i).startsWith(String.format(Locale.ROOT,"%02d / 11",i+1)),"progress count");
            text.append(slide.title).append(' ').append(slide.body).append(' ').append(slide.hint).append(' ');
        }
        check(scenes.size()==11&&scenes.containsAll(Arrays.asList(0,1,2,3,4,5,6,7,8,9,10)),"compatible scene ids");
        for(String feature:new String[]{"Рисование пальцем","Разведите два пальца","В пределах круга","Целый штрих","Слои","разблокированном слое","Отменить","Повторить","Действия тапов и нажатий","Настройки → Связь и мой почерк","Писать ответы на холст","Мой почерк","временно сгенерированы","растровыми страницами","PDF — все страницы","PNG — текущая","не становится редактируемым"})
            check(text.indexOf(feature)>=0,"required actual feature: "+feature);
        check(text.indexOf("Настройки → Обновления Folio → Проверить обновления")>=0&&text.indexOf("только после подтверждения Android")>=0,"verified updater menu, explicit Android confirmation");
        System.out.println("PASS "+checks+" onboarding content/navigation assertions");
    }
}
