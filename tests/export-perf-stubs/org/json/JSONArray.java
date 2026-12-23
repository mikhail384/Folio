package org.json;
public class JSONArray {
    private static UnsupportedOperationException unsupported(){return new UnsupportedOperationException("JSON unavailable in desktop geometry tests");}
    public JSONArray put(Object value){throw unsupported();}
    public int length(){throw unsupported();}
    public double getDouble(int n){throw unsupported();}
    public JSONObject getJSONObject(int n){throw unsupported();}
}
