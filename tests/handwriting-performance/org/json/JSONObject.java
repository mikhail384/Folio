package org.json;
import java.util.*;
/** In-memory object for pure geometry tests. Parsing and device I/O are deliberately unsupported. */
public class JSONObject {
    private final Map<String,Object> data=new LinkedHashMap<>();
    public JSONObject(){}
    public JSONObject(String text){throw new UnsupportedOperationException("JSON parse excluded");}
    @Override public String toString(){return data.toString();}
    public JSONObject put(String name,Object value){data.put(name,value);return this;}
    public JSONArray optJSONArray(String n){Object v=data.get(n);return v instanceof JSONArray?(JSONArray)v:null;}
    public JSONObject optJSONObject(String n){Object v=data.get(n);return v instanceof JSONObject?(JSONObject)v:null;}
    public JSONArray getJSONArray(String n){JSONArray v=optJSONArray(n);if(v==null)throw new JSONException(n);return v;}
    public String getString(String n){Object v=data.get(n);if(!(v instanceof String))throw new JSONException(n);return (String)v;}
    public int getInt(String n){Object v=data.get(n);if(!(v instanceof Number))throw new JSONException(n);return ((Number)v).intValue();}
    public String optString(String n){return optString(n,"");}
    public String optString(String n,String d){Object v=data.get(n);return v instanceof String?(String)v:d;}
    public int optInt(String n,int d){Object v=data.get(n);return v instanceof Number?((Number)v).intValue():d;}
    public long optLong(String n,long d){Object v=data.get(n);return v instanceof Number?((Number)v).longValue():d;}
    public double optDouble(String n,double d){Object v=data.get(n);return v instanceof Number?((Number)v).doubleValue():d;}
    public boolean optBoolean(String n,boolean d){Object v=data.get(n);return v instanceof Boolean?(Boolean)v:d;}
    public Iterator<String> keys(){return data.keySet().iterator();}
}
