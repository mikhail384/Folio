package ru.folio.notes;

import android.graphics.Bitmap;

class OcrStudio {
    static final class Recognition {String text="";int confidence;}
    Recognition recognizeForVerification(Bitmap image){return new Recognition();}
}
