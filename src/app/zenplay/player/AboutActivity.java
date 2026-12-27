package app.zenplay.player;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.videolan.libvlc.LibVLC;

/** About screen: version, engines, license notices (v2.2). */
public class AboutActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Ui.init(this);
        Ui.applyDirection(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 28));
        scroll.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageButton back = Ui.iconButton(this, R.drawable.ic_back, Lang.t("back"));
        back.setOnClickListener(v -> finish());
        top.addView(back);
        top.addView(Ui.text(this, Lang.tr(" VM Player সম্পর্কে"), 22, Ui.TEXT, true));
        root.addView(top);

        String vlc = "";
        try { vlc = LibVLC.version(); } catch (Throwable ignored) {}

        android.widget.ImageView aboutLogo = Ui.logoView(this, 120);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                Ui.dp(this, 120), Ui.dp(this, 120));
        alp.gravity = Gravity.CENTER_HORIZONTAL;
        alp.topMargin = Ui.dp(this, 18);
        root.addView(aboutLogo, alp);
        TextView name = Ui.text(this, "VM Player v" + CrashLog.versionName(this),
                24, Ui.ACCENT, true);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = Ui.dp(this, 14);
        root.addView(name, nlp);
        TextView full = Ui.text(this, "Video Music Player", 15, Ui.MUTED, false);
        full.setGravity(Gravity.CENTER);
        root.addView(full);
        add(root, "All-in-one Video + Music + Online Stream Player।\n"
                + Lang.tr("কোনো জোর করে বিজ্ঞাপন নেই • Offline friendly • বাংলা UI"), 15, false);
        Button checkUpdate = Ui.button(this, Lang.t("check_updates"), true);
        checkUpdate.setOnClickListener(v -> UpdateManager.checkManually(this));
        LinearLayout.LayoutParams cul = new LinearLayout.LayoutParams(-1, -2);
        cul.topMargin = Ui.dp(this, 18);
        root.addView(checkUpdate, cul);
        add(root, Lang.tr("Engine"), 17, true);
        add(root, "• Power engine: libVLC " + vlc + Lang.tr(" (VLC-র engine) — software decoding, ")
                + Lang.tr("MKV/AVI/FLV/WMA/AC3/DTSসহ প্রায় সব format, SMB/FTP/RTSP, Cast।\n")
                + Lang.tr("• Built-in engine: Media3 ExoPlayer — ফোনের hardware ")
                + Lang.tr("decoder দিয়ে 4K পর্যন্ত মসৃণ; এটাই ডিফল্ট, Auto mode-এ ")
                + Lang.tr("সমস্যা হলে নিজে Power engine-এ যাবে।\n")
                + Lang.tr("• গান: নিজস্ব foreground service — equalizer, lyrics, ")
                + Lang.tr("• HEVC: Built-in engine-এর নিজস্ব software decoder ")
                + Lang.tr("(FFmpeg) — ফোনের chip HEVC না পারলেও Built-in-এই চলবে।\n")
                + Lang.tr("• Documents: PDF, HTML আর text file পড়া যাবে।\n")
                + "crossfade/gapless, Android Auto, home-screen widget।", 14, false);
        add(root, Lang.tr("License notice"), 17, true);
        add(root, "• libVLC (VideoLAN) — GNU Lesser General Public License (LGPL) "
                + Lang.tr("v2.2 বা তার পরের version। Power engine-এর native library ")
                + Lang.tr("এই license-এর অধীনে ব্যবহৃত।\n")
                + Lang.tr("• JAudioTagger (গানের tag editing) — GNU Lesser General ")
                + "Public License (LGPL)।\n"
                + "• FFmpeg 6.1.2 (HEVC software decoder, libvmhevc) — GNU Lesser "
                + "General Public License (LGPL) v2.1 or later.\n"
                + "• AndroidX Media3 ExoPlayer, AndroidX Core, Guava — "
                + "Apache License 2.0।\n"
                + Lang.tr("• VM Player-এর নিজের code এই app-এর অংশ।\n\n")
                + Lang.tr("এই app কখনো public করা হলে (Play Store / public download / বিক্রি) ")
                + Lang.tr("আগে LGPL-এর শর্ত (license notice রাখা, library-র source পাওয়ার ")
                + Lang.tr("ব্যবস্থা ইত্যাদি) পূরণ করতে হবে। নিজের ফোনে ব্যবহারে কোনো সমস্যা নেই।"),
                14, false);
        add(root, Lang.tr("Privacy"), 17, true);
        add(root, Lang.tr("• কোনো account লাগে না, কোনো তথ্য কোথাও পাঠানো হয় না।\n")
                + Lang.tr("• আপডেট চেক শুধু GitHub-এ নতুন সংস্করণ আছে কিনা দেখে; ")
                + Lang.tr("Settings থেকে বন্ধ করা যায়।\n")
                + Lang.tr("• Crash log শুধু এই ফোনেই থাকে — Settings থেকে আপনি নিজে ")
                + Lang.tr("share করলেই কেবল বাইরে যাবে।\n")
                + Lang.tr("• Network location-এর link-এ password থাকলে সেটা app-এর ")
                + Lang.tr("private জায়গায় সেভ থাকে।"), 14, false);
        setContentView(scroll);
    }

    private void add(LinearLayout root, String s, float sp, boolean bold) {
        TextView t = Ui.text(this, s, sp, bold ? Ui.ACCENT : Ui.TEXT, bold);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, bold ? 20 : 8);
        root.addView(t, lp);
    }
}
