package ru.folio.notes;
import android.view.View;import android.widget.LinearLayout;
class Studio {
    static final int MUTED=0;
    static LinearLayout row(MainActivity a,String icon,String title,String detail,Runnable r){return null;}
    static void addCard(MainActivity a,LinearLayout box,View view){}
    static class Toggle extends View{Toggle(MainActivity a,boolean b,java.util.function.Consumer<Boolean> listener){super(null);}}
    static class Sheet{void dismissThen(Runnable action){if(action!=null)action.run();}void show(){}}
    static class Builder{Builder(MainActivity a){}Builder setTitle(String s){return this;}Builder setView(View v){return this;}Builder setPositiveButton(String s,Object l){return this;}Sheet create(){return new Sheet();}void show(){}}
}
