package ru.folio.notes;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;

/** First-run feature tour; replayable from settings and library. Does not touch any notebook. */
final class Onboarding extends FrameLayout {
    static final String SEEN="onboarding_studio_seen";
    final MainActivity a;int index;FeatureDemo demo;LinearLayout copy,stage;ScrollView scroll;
    TextView title,description,counter,hint,next,back;Dots dots;
    float downX,downY;boolean closing,launchSetup;

    Onboarding(MainActivity a,int page){
        super(a);this.a=a;index=OnboardingContent.clamp(page);
        setBackgroundColor(Studio.BG);setClickable(true);setFocusableInTouchMode(true);
        setContentDescription("Знакомство с Folio");build();
    }
    static void show(MainActivity a,boolean force){
        if(a.intro!=null)return;
        if(!force&&a.prefs.getBoolean(SEEN,false)){
            if(a.prefs.getBoolean(HandwritingSetup.PENDING,false))HandwritingSetup.show(a,true);return;
        }
        if(a.canvas!=null)a.canvas.finishGesture(false);
        a.intro=new Onboarding(a,0);a.root.addView(a.intro,new FrameLayout.LayoutParams(-1,-1));
        a.intro.requestFocus();a.systemBars(false);Studio.enter(a.intro,0);
        if(a.rotation!=null)a.rotation.update();
    }
    void build(){
        removeAllViews();boolean tablet=a.wide();int margin=tablet?42:16;
        LinearLayout layout=a.column();a.pad(layout,margin,14);
        addView(layout,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout head=a.row();TextView brand=a.text("folio",30,Studio.TEXT,true);brand.setLetterSpacing(-.06f);head.addView(brand);
        if(tablet){a.space(head,14);TextView badge=Studio.eyebrow(a,"БЫСТРЫЙ СТАРТ");head.addView(badge);}
        a.stretch(head);
        TextView skip=Studio.button(a,"Пропустить",false,()->finish(true));skip.setContentDescription("Пропустить знакомство с Folio");
        if(!tablet)a.pad(skip,10,12);head.addView(skip);
        layout.addView(head,new LinearLayout.LayoutParams(-1,-2));

        stage=new LinearLayout(a);stage.setOrientation(tablet?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        stage.setGravity(Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams stageLp=new LinearLayout.LayoutParams(-1,0,1);
        stageLp.topMargin=a.dp(14);stageLp.bottomMargin=a.dp(12);layout.addView(stage,stageLp);
        scroll=new ScrollView(a);scroll.setFillViewport(tablet);scroll.setVerticalScrollBarEnabled(true);
        LinearLayout reading=a.column();reading.setGravity(Gravity.TOP);
        scroll.addView(reading,new ScrollView.LayoutParams(-1,-2));
        copy=a.column();a.pad(copy,tablet?28:20,tablet?28:18);
        copy.setBackground(Studio.surface(Studio.SURFACE,24,getResources().getDisplayMetrics().density));
        counter=Studio.eyebrow(a,"");counter.setLetterSpacing(.08f);copy.addView(counter);
        title=a.text("",tablet?41:28,Studio.TEXT,true);title.setLetterSpacing(-.035f);
        title.setLineSpacing(a.dp(3),1);if(android.os.Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);copy.addView(title);
        description=a.text("",tablet?18:15,Studio.TEXT,false);description.setLineSpacing(a.dp(5),1);
        LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(-1,-2);dl.topMargin=a.dp(17);copy.addView(description,dl);
        LinearLayout hintBox=a.column();a.pad(hintBox,14,12);
        hintBox.setBackground(Studio.surface(Studio.CARD,16,getResources().getDisplayMetrics().density));
        TextView hintTitle=a.text("ПОДСКАЗКА",10,Studio.ACCENT,true);hintTitle.setLetterSpacing(.08f);hintBox.addView(hintTitle);
        hint=a.text("",tablet?15:13,Studio.TEXT,false);hint.setLineSpacing(a.dp(3),1);
        LinearLayout.LayoutParams hl=new LinearLayout.LayoutParams(-1,-2);hl.topMargin=a.dp(6);hintBox.addView(hint,hl);
        LinearLayout.LayoutParams boxLp=new LinearLayout.LayoutParams(-1,-2);boxLp.topMargin=a.dp(18);copy.addView(hintBox,boxLp);

        demo=new FeatureDemo(a,OnboardingContent.SLIDES[index].scene);demo.tour=true;
        if(tablet){
            reading.addView(copy,new LinearLayout.LayoutParams(-1,-2));
            stage.addView(scroll,new LinearLayout.LayoutParams(0,-1,.45f));a.space(stage,22);
            stage.addView(demo,new LinearLayout.LayoutParams(0,-1,.55f));
        }else{
            int available=a.getResources().getConfiguration().screenHeightDp;
            int illustration=Math.max(150,Math.min(280,Math.round(available*.34f)));
            reading.addView(demo,new LinearLayout.LayoutParams(-1,a.dp(illustration)));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=a.dp(10);reading.addView(copy,cp);
            stage.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        }
        LinearLayout footer=a.column();dots=new Dots();footer.addView(dots,new LinearLayout.LayoutParams(-1,a.dp(22)));
        LinearLayout buttons=a.row();
        back=Studio.button(a,"Назад",false,()->go(index-1));back.setContentDescription("Предыдущий шаг");
        next=Studio.button(a,"Дальше",true,()->{if(index==OnboardingContent.count()-1)finish(true);else go(index+1);});
        if(tablet){a.stretch(buttons);buttons.addView(back);a.space(buttons,10);buttons.addView(next);}
        else {buttons.addView(back,new LinearLayout.LayoutParams(0,-2,1));a.space(buttons,10);buttons.addView(next,new LinearLayout.LayoutParams(0,-2,1));}
        footer.addView(buttons,new LinearLayout.LayoutParams(-1,-2));layout.addView(footer,new LinearLayout.LayoutParams(-1,-2));fill();
    }
    void fill(){
        index=OnboardingContent.clamp(index);OnboardingContent.Slide slide=OnboardingContent.SLIDES[index];
        counter.setText(OnboardingContent.counter(index));title.setText(slide.title);description.setText(slide.body);hint.setText(slide.hint);
        boolean last=index==OnboardingContent.count()-1;next.setText(last?"Готово":"Дальше");
        next.setContentDescription(last?"Завершить знакомство с Folio":"Следующий шаг");
        back.setEnabled(index>0);back.setAlpha(index==0?.45f:1f);
        dots.invalidate();demo.scene(slide.scene);scroll.scrollTo(0,0);
        announceForAccessibility(counter.getText()+". "+title.getText());
    }
    void go(int target){
        if(!OnboardingContent.valid(target)||target==index||closing)return;
        int direction=target>index?1:-1;stage.animate().cancel();index=target;fill();
        if(!Studio.motion()){stage.setAlpha(1);stage.setTranslationX(0);return;}
        stage.setAlpha(.78f);stage.setTranslationX(a.dp(10)*direction);
        stage.animate().alpha(1).translationX(0).setDuration(210).setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }
    void finish(boolean remember){
        if(closing)return;closing=true;launchSetup=remember&&!a.prefs.getBoolean(HandwritingSetup.SEEN,false);
        if(remember){android.content.SharedPreferences.Editor e=a.prefs.edit().putBoolean(SEEN,true);if(launchSetup)e.putBoolean(HandwritingSetup.PENDING,true);e.apply();}
        if(!Studio.motion()){closeNow();return;}
        animate().alpha(0).translationY(a.dp(-16)).setDuration(220).withEndAction(this::closeNow).start();
    }
    void closeNow(){
        animate().cancel();stage.animate().cancel();
        if(getParent() instanceof ViewGroup)((ViewGroup)getParent()).removeView(this);
        if(a.intro==this)a.intro=null;if(a.rotation!=null)a.rotation.update();
        if(launchSetup&&!a.isFinishing()&&!a.isDestroyed()){launchSetup=false;HandwritingSetup.show(a,true);}
    }
    public boolean onInterceptTouchEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN){downX=event.getX();downY=event.getY();}
        return event.getActionMasked()==MotionEvent.ACTION_MOVE&&Math.abs(event.getX()-downX)>a.dp(28)
                &&Math.abs(event.getX()-downX)>Math.abs(event.getY()-downY)*1.4f;
    }
    public boolean onTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_UP&&Math.abs(e.getX()-downX)>a.dp(65))go(index+(e.getX()<downX?1:-1));
        return true;
    }
    /** Compact segmented progress. Accessible navigation is via the reliably sized buttons. */
    final class Dots extends View {
        final Paint paint=new Paint(3);
        Dots(){super(a);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        protected void onDraw(Canvas c){
            float gap=Math.min(a.dp(5),getWidth()/(float)(OnboardingContent.count()*3)),length=(getWidth()-gap*(OnboardingContent.count()-1))/OnboardingContent.count();
            float x=0,top=(getHeight()-a.dp(4))/2f;
            for(int i=0;i<OnboardingContent.count();i++){
                paint.setColor(i<=index?Studio.ACCENT:Studio.LINE);
                c.drawRoundRect(x,top,x+length,top+a.dp(4),a.dp(2),a.dp(2),paint);x+=length+gap;
            }
        }
        public boolean onTouchEvent(MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_UP&&getWidth()>0){
                int target=OnboardingContent.clamp((int)(e.getX()/getWidth()*OnboardingContent.count()));
                go(target);performClick();
            }return true;
        }
        public boolean performClick(){super.performClick();return true;}
    }
}
