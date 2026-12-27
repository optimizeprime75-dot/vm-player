package app.zenplay.player;

import android.content.Context;

/** v4.1.0: shared aspect mode. Aspect ALWAYS preserved,
 * never stretched/squeezed (user correction). Default Auto
 * = Fit: landscape video width equals screen width, centred
 * vertically, only small equal top/bottom bars, no left or
 * right black bar. Fill = same ratio, slight crop to cover.
 * Explicit user choice persists across engines. */
public final class AspectMode {
    public static final String AUTO="auto", FIT="fit", FILL="fill",
        STRETCH="stretch";
    private AspectMode(){}
    public static String get(Context c){
        String m=c.getSharedPreferences("settings",Context.MODE_PRIVATE)
            .getString("aspectMode",AUTO);
        return valid(m)?m:AUTO;
    }
    public static void set(Context c,String m){
        if(!valid(m)) m=AUTO;
        c.getSharedPreferences("settings",Context.MODE_PRIVATE)
            .edit().putString("aspectMode",m).commit();
        CrashLog.note(c,"aspect mode selected: "+m);
    }
    static boolean valid(String m){
        // Legacy stretch/16:9/4:3 distorted the picture; they
        // now fall back to Auto (correct aspect).
        return AUTO.equals(m)||FIT.equals(m)||FILL.equals(m);
    }
    public static String effective(String m,int pw,int ph,boolean pip){
        if(!AUTO.equals(m)) return m;
        return FIT;
    }
    /** Returns {w,h} centred in parent pw x ph. */
    public static int[] size(String mode,int pw,int ph,int vw,int vh,boolean pip){
        String m=effective(mode,pw,ph,pip);
        if(vw<=0||vh<=0) return new int[]{pw,ph};
        float ratio=(float)vw/vh;
        float screen=(float)pw/ph; int w,h;
        if(FILL.equals(m)){
            if(ratio>screen){h=ph;w=Math.round(ph*ratio);}
            else{w=pw;h=Math.round(pw/ratio);}
        }else{
            if(ratio>screen){w=pw;h=Math.round(pw/ratio);}
            else{h=ph;w=Math.round(ph*ratio);}
        }
        return new int[]{w,h};
    }
}
