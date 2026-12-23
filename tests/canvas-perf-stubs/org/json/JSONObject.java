package org.json;
// Compile-only stub for desktop geometry tests. JSON methods must not be used.
public class JSONObject {
    private static UnsupportedOperationException unsupported(){return new UnsupportedOperationException("JSON unavailable in desktop geometry tests");}
    public JSONObject(){}
    public JSONObject put(String k,Object v){throw unsupported();}
    public String getString(String k){throw unsupported();}
    public int getInt(String k){throw unsupported();}
    public String optString(String k,String d){throw unsupported();}
    public int optInt(String k,int d){throw unsupported();}
    public double optDouble(String k,double d){throw unsupported();}
    public long optLong(String k,long d){throw unsupported();}
    public boolean optBoolean(String k,boolean d){throw unsupported();}
    public JSONArray optJSONArray(String k){throw unsupported();}
    public JSONArray getJSONArray(String k){throw unsupported();}
}
