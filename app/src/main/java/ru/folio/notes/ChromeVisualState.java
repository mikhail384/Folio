package ru.folio.notes;

import java.util.Objects;

/** Last presented chrome state. Unchanged views need no redraw/accessibility mutation. */
final class ChromeVisualState {
    private boolean initialized,enabled,selected;
    private int color;
    private String variant;
    boolean update(int nextColor,boolean nextEnabled,boolean nextSelected,String nextVariant){
        if(initialized&&color==nextColor&&enabled==nextEnabled&&selected==nextSelected&&Objects.equals(variant,nextVariant))return false;
        initialized=true;color=nextColor;enabled=nextEnabled;selected=nextSelected;variant=nextVariant;
        return true;
    }
}
