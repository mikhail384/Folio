package org.json;
// Compile-only test stub, except quote() for the production streaming writer.
// No DOM API is implemented. No Android JSON implementation is claimed.
public class JSONObject {
    private static UnsupportedOperationException unsupported(){return new UnsupportedOperationException("JSON unavailable in desktop geometry tests");}
    public JSONObject(){}
    public static String quote(String value){
        if(value==null||value.isEmpty())return "\"\"";
        StringBuilder out=new StringBuilder(value.length()+2).append('"');
        for(int i=0;i<value.length();i++){
            char c=value.charAt(i);
            switch(c){
                case '"':case '\\':case '/':out.append('\\').append(c);break;
                case '\b':out.append("\\b");break;
                case '\f':out.append("\\f");break;
                case '\n':out.append("\\n");break;
                case '\r':out.append("\\r");break;
                case '\t':out.append("\\t");break;
                default:if(c<0x20){out.append("\\u");for(int shift=12;shift>=0;shift-=4)out.append("0123456789abcdef".charAt((c>>>shift)&15));}else out.append(c);
            }
        }
        return out.append('"').toString();
    }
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
