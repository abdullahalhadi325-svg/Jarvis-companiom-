package com.hadi.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * On-device reflexes: instant commands handled locally, no network.
 * Anything not understood is escalated to Backend.escalate(...);
 * if even that is unavailable, Hadi gets an honest reply, never a fake one.
 *
 * History is recorded by the caller (MainActivity), not duplicated here.
 * Bangla (script + Banglish) and English commands both work.
 */
public final class Reflex {

    public interface Cb {
        void reply(String text);
    }

    private Reflex() {}

    private static boolean torchOn = false;

    // =========================================================================
    // Entry point
    // =========================================================================
    public static void handle(final Activity a, String rawInput, final Cb cb) {
        if (cb == null) return;
        final String input = rawInput == null ? "" : rawInput.trim();
        if (a == null || input.isEmpty()) {
            cb.reply("কিছু শুনতে পাইনি, Hadi। আবার বলো।");
            return;
        }
        final Cb wrapped = new Cb() {
            @Override public void reply(String text) {
                String t = text == null || text.trim().isEmpty()
                        ? "হুম, উত্তরটা ফাঁকা এলো। আবার চেষ্টা করো।" : text.trim();
                cb.reply(t);
            }
        };

        String q = normalize(input);
        try {
            if (dispatch(a, input, q, wrapped)) return;
        } catch (Exception e) {
            wrapped.reply("ওটা করতে গিয়ে আটকে গেলাম ("
                    + e.getClass().getSimpleName() + ")। আবার বলো তো।");
            return;
        }

        // Unknown locally -> brain. Honest fallback if brain is absent/down.
        try {
            Backend.escalate(a, input, wrapped);
        } catch (Throwable t) {
            wrapped.reply("এটা আমার on-device reflex-এ নেই, আর brain-এর "
                    + "সাথেও এখন যোগাযোগ হচ্ছে না। একটু পরে আবার বলো, "
                    + "অথবা \"help\" লিখলে আমি যা যা পারি দেখিয়ে দিচ্ছি।");
        }
    }

    /** @return true if handled locally. */
    private static boolean dispatch(Activity a, String input, String q, Cb cb) {
        // Greetings / help -----------------------------------------------------
        if (isAny(q, "hi", "hello", "hey", "assalamu alaikum", "salam",
                "আসসালামু আলাইকুম", "হাই", "হ্যালো")) {
            cb.reply("ওয়ালাইকুম আসসালাম, Hadi। বলো, কী করবো?");
            return true;
        }
        if (containsAny(q, "help", "ki ki paro", "কী কী পারো", "কি কি পারো",
                "তুমি কী পারো")) {
            cb.reply("আমি on-device যা পারি:\n"
                    + "• \"open YouTube\" / \"ফেসবুক খোলো\" — app খোলা\n"
                    + "• \"torch on/off\" — টর্চ\n"
                    + "• \"battery\", \"storage\", \"usage\", \"device\" — ফোনের হিসাব\n"
                    + "• \"কয়টা বাজে\", \"আজকের তারিখ\", \"নামাজের সময়\"\n"
                    + "• \"remind me in 10 minutes to drink water\" — reminder\n"
                    + "• \"call <নাম>\" — contact-কে call\n"
                    + "• \"focus 25 minutes\" / \"focus off\" / \"emergency pass\"\n"
                    + "• \"notifications\", \"contacts\", \"organizer\"\n"
                    + "এর বাইরের সবকিছু brain-এর কাছে যাবে।");
            return true;
        }

        // Torch ------------------------------------------------------------------
        if (containsAny(q, "torch", "flashlight", "টর্চ", "লাইট জ্বালাও",
                "লাইট জালাও", "লাইট বন্ধ")) {
            boolean wantOn;
            if (containsAny(q, "off", "bondho", "বন্ধ", "নিভাও", "নেভাও")) {
                wantOn = false;
            } else if (containsAny(q, "on", "jalo", "জ্বালাও", "জালাও", "চালু")) {
                wantOn = true;
            } else {
                wantOn = !torchOn;
            }
            cb.reply(setTorch(a, wantOn));
            return true;
        }

        // Wake word on/off ---------------------------------------------------------
        if (containsAny(q, "wake word", "wakeword")) {
            if (containsAny(q, "off", "bondho", "বন্ধ", "stop")) {
                WakeService.stop(a);
                cb.reply("Wake word বন্ধ করে দিলাম।");
            } else {
                WakeService.start(a);
                cb.reply("Wake word চালু — \"Jarvis\" বললেই শুনবো। "
                        + "Mic permission দেওয়া না থাকলে Permissions থেকে দাও।");
            }
            return true;
        }

        // Focus ----------------------------------------------------------------------
        if (containsAny(q, "emergency pass", "ইমার্জেন্সি পাস")) {
            FocusStore.pass(a);
            cb.reply("Emergency pass দিলাম — " + FocusStore.PASS_MINUTES
                    + " মিনিট blocked app খুলবে। তারপর আবার lock।");
            return true;
        }
        if (q.startsWith("focus") || q.contains("ফোকাস")) {
            if (containsAny(q, "off", "stop", "bondho", "বন্ধ", "শেষ")) {
                FocusStore.set(a, 0L);
                cb.reply("Focus lock বন্ধ করে দিলাম।");
                return true;
            }
            Integer mins = parseMinutes(q);
            if (mins != null && mins > 0) {
                FocusStore.set(a, System.currentTimeMillis() + mins * 60_000L);
                cb.reply("Focus lock চালু — " + mins + " মিনিট। "
                        + FocusStore.state(a));
                return true;
            }
            cb.reply(FocusStore.state(a)
                    + "\nচালু করতে বলো: \"focus 25 minutes\"।");
            return true;
        }

        // Reminder list (before create, since it also contains "remind") ------------
        if (containsAny(q, "reminder list", "reminders", "আমার reminder",
                "reminder dekhao", "reminder দেখাও")) {
            cb.reply(Schedule.text(a));
            return true;
        }

        // Reminder ---------------------------------------------------------------------
        if (containsAny(q, "remind", "reminder", "mone koriye", "মনে করিয়ে",
                "মনে করাইয়া", "রিমাইন্ডার")) {
            cb.reply(makeReminder(a, input, q));
            return true;
        }

        // Prayer -------------------------------------------------------------------------
        if (containsAny(q, "prayer", "namaz", "azan", "নামাজ", "আজান",
                "ফজর", "মাগরিব", "এশা")) {
            double[] ll = latLon(a);
            Calendar now = Calendar.getInstance();
            cb.reply("🕌 আজকের নামাজের সময়:\n"
                    + Prayer.summary(ll[0], ll[1], now).replace(" · ", "\n")
                    + "\nপরের নামাজ: " + Prayer.next(ll[0], ll[1], now));
            return true;
        }

        // Call a contact ------------------------------------------------------------------
        if (q.startsWith("call ") || q.startsWith("phone ")
                || q.contains("কল করো") || q.contains("ফোন করো")
                || q.contains("call koro") || q.contains("phone koro")) {
            cb.reply(callContact(a, input, q));
            return true;
        }

        // Device facts ----------------------------------------------------------------------
        if (containsAny(q, "battery", "charge", "ব্যাটারি", "চার্জ")) {
            cb.reply(firstLines(DeviceInfo.summary(a), 2));
            return true;
        }
        if (containsAny(q, "storage", "space", "স্টোরেজ", "জায়গা কত",
                "মেমোরি কত")) {
            cb.reply(storageAnswer(a));
            return true;
        }
        if (containsAny(q, "usage", "data khoroch", "ডাটা খরচ", "data usage")) {
            cb.reply(DeviceInfo.usage(a));
            return true;
        }
        if (containsAny(q, "notification", "নোটিফিকেশন")) {
            cb.reply(JarvisNotificationListenerService.digestText(a));
            return true;
        }
        if (containsAny(q, "organizer", "duplicate", "ডুপ্লিকেট", "file sajao",
                "ফাইল সাজাও")) {
            cb.reply(DeviceInfo.organizer(a));
            return true;
        }
        if (q.equals("contacts") || containsAny(q, "contact list",
                "কন্টাক্ট লিস্ট", "contacts dekhao")) {
            cb.reply(DeviceInfo.contacts(a));
            return true;
        }
        if (containsAny(q, "device", "phone info", "ফোনের অবস্থা",
                "summary", "সামারি")) {
            cb.reply(DeviceInfo.summary(a));
            return true;
        }
        // Date / time -------------------------------------------------------------------------
        if (containsAny(q, "date", "tarikh", "তারিখ", "আজ কী বার",
                "আজ কি বার", "কোন দিন")) {
            cb.reply("আজ " + new SimpleDateFormat("EEEE, dd MMMM yyyy",
                    Locale.US).format(new Date()) + "।");
            return true;
        }
        if (containsAny(q, "time", "koyta baje", "কয়টা বাজে", "সময় কত",
                "এখন কয়টা")) {
            cb.reply("এখন " + new SimpleDateFormat("hh:mm a", Locale.US)
                    .format(new Date()) + " বাজে।");
            return true;
        }

        // Open an app ----------------------------------------------------------------------------
        String appQuery = appQueryOf(input, q);
        if (appQuery != null && !appQuery.isEmpty()) {
            String result = openApp(a, appQuery);
            if (result != null) {
                cb.reply(result);
                return true;
            }
            cb.reply("\"" + appQuery + "\" নামে কোনো app পেলাম না, Hadi। "
                    + "নামটা আরেকবার ঠিক করে বলো।");
            return true;
        }

        // Bare app name ("youtube", "ফেসবুক") — exact match only, so a
        // question that merely mentions an app still reaches the brain.
        if (q.split("\\s+").length <= 3) {
            String result = openAppExact(a, input.trim());
            if (result != null) {
                cb.reply(result);
                return true;
            }
        }

        return false; // -> Backend
    }

    // =========================================================================
    // Open app by name / package
    // =========================================================================
    private static final Map<String, String> ALIASES = new HashMap<>();
    static {
        ALIASES.put("facebook", "com.facebook.katana");
        ALIASES.put("ফেসবুক", "com.facebook.katana");
        ALIASES.put("fb", "com.facebook.katana");
        ALIASES.put("messenger", "com.facebook.orca");
        ALIASES.put("মেসেঞ্জার", "com.facebook.orca");
        ALIASES.put("whatsapp", "com.whatsapp");
        ALIASES.put("হোয়াটসঅ্যাপ", "com.whatsapp");
        ALIASES.put("youtube", "com.google.android.youtube");
        ALIASES.put("ইউটিউব", "com.google.android.youtube");
        ALIASES.put("instagram", "com.instagram.android");
        ALIASES.put("ইনস্টাগ্রাম", "com.instagram.android");
        ALIASES.put("chrome", "com.android.chrome");
        ALIASES.put("gmail", "com.google.android.gm");
        ALIASES.put("maps", "com.google.android.apps.maps");
        ALIASES.put("telegram", "org.telegram.messenger");
        ALIASES.put("tiktok", "com.zhiliaoapp.musically");
        ALIASES.put("টিকটক", "com.zhiliaoapp.musically");
        ALIASES.put("imo", "com.imo.android.imoim");
        ALIASES.put("bkash", "com.bKash.customerapp");
        ALIASES.put("বিকাশ", "com.bKash.customerapp");
        ALIASES.put("camera", "");      // handled via intent below
        ALIASES.put("ক্যামেরা", "");
        ALIASES.put("settings", "");    // handled via intent below
        ALIASES.put("সেটিংস", "");
    }

    private static String appQueryOf(String input, String q) {
        String[] prefixes = {"open ", "launch ", "start ", "run ",
                "খোলো ", "চালু করো ", "ওপেন করো "};
        for (String p : prefixes) {
            if (q.startsWith(p)) return input.substring(p.length()).trim();
        }
        String[] suffixes = {" খোলো", " চালু করো", " ওপেন করো",
                " kholo", " chalu koro", " open koro"};
        for (String s : suffixes) {
            if (q.endsWith(s)) {
                return input.substring(0, input.length() - s.length()).trim();
            }
        }
        return null;
    }

    /** Bare-name variant: alias or exact label/package match only. */
    private static String openAppExact(Activity a, String query) {
        String key = query.trim().toLowerCase(Locale.US)
                .replaceAll("[.!?।]+$", "").trim();
        if (ALIASES.containsKey(key) || key.contains(".")) {
            return openApp(a, query);
        }
        try {
            PackageManager pm = a.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            if (apps != null) {
                for (ResolveInfo ri : apps) {
                    if (ri.activityInfo == null) continue;
                    CharSequence label = ri.loadLabel(pm);
                    if (label != null
                            && label.toString().trim().equalsIgnoreCase(key)) {
                        return openApp(a, query);
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /** @return reply text if launched, null if no such app. */
    private static String openApp(Activity a, String query) {
        String key = query.trim().toLowerCase(Locale.US)
                .replaceAll("[.!?।]+$", "").trim();
        if (key.isEmpty()) return null;

        // Special intents
        if (key.equals("camera") || key.equals("ক্যামেরা")) {
            try {
                a.startActivity(new Intent(
                        android.provider.MediaStore.ACTION_IMAGE_CAPTURE));
                return "Camera খুললাম।";
            } catch (Exception e) {
                return "Camera খোলা যায়নি।";
            }
        }
        if (key.equals("settings") || key.equals("সেটিংস")) {
            try {
                a.startActivity(new Intent(Settings.ACTION_SETTINGS));
                return "Settings খুললাম।";
            } catch (Exception e) {
                return "Settings খোলা যায়নি।";
            }
        }

        PackageManager pm = a.getPackageManager();

        // Alias / exact package first
        String aliasPkg = ALIASES.get(key);
        if (aliasPkg != null && !aliasPkg.isEmpty()
                && launchPackage(a, aliasPkg)) {
            return labelOf(a, aliasPkg) + " খুললাম।";
        }
        if (key.contains(".") && launchPackage(a, key)) {
            return labelOf(a, key) + " খুললাম।";
        }

        // Search launchable apps by label / package
        String bestPkg = null;
        String bestLabel = null;
        int bestScore = 0;
        try {
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            if (apps != null) {
                for (ResolveInfo ri : apps) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (pkg == null || pkg.equals(a.getPackageName())) continue;
                    CharSequence labelCs = ri.loadLabel(pm);
                    String label = labelCs == null ? pkg : labelCs.toString();
                    int score = matchScore(key, label, pkg);
                    if (score > bestScore) {
                        bestScore = score;
                        bestPkg = pkg;
                        bestLabel = label;
                    }
                }
            }
        } catch (Exception ignored) {}

        if (bestPkg == null || bestScore < 40) {
            // Fallback: every installed app (needs QUERY_ALL_PACKAGES on 30+,
            // harmless where not granted — list just comes back filtered).
            try {
                List<ApplicationInfo> all = pm.getInstalledApplications(0);
                for (ApplicationInfo ai : all) {
                    if (ai.packageName.equals(a.getPackageName())) continue;
                    CharSequence labelCs = pm.getApplicationLabel(ai);
                    String label = labelCs == null
                            ? ai.packageName : labelCs.toString();
                    int score = matchScore(key, label, ai.packageName);
                    if (score > bestScore) {
                        bestScore = score;
                        bestPkg = ai.packageName;
                        bestLabel = label;
                    }
                }
            } catch (Exception ignored) {}
        }

        if (bestPkg != null && bestScore >= 40 && launchPackage(a, bestPkg)) {
            return bestLabel + " খুললাম।";
        }
        return null;
    }

    private static int matchScore(String key, String label, String pkg) {
        String l = label.toLowerCase(Locale.US).trim();
        String p = pkg.toLowerCase(Locale.US);
        if (l.equals(key)) return 100;
        if (p.equals(key)) return 100;
        if (l.startsWith(key)) return 80;
        if (l.contains(key)) return 60;
        // Last package segment, e.g. "katana" / "youtube"
        String last = p.substring(p.lastIndexOf('.') + 1);
        if (last.equals(key)) return 70;
        if (p.contains(key)) return 40;
        // Word-wise: "google maps" query vs "Maps" label etc.
        for (String w : key.split("\\s+")) {
            if (w.length() >= 3 && l.contains(w)) return 50;
        }
        return 0;
    }

    private static boolean launchPackage(Activity a, String pkg) {
        try {
            Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            a.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String labelOf(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            CharSequence label = pm.getApplicationLabel(
                    pm.getApplicationInfo(pkg, 0));
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {}
        return pkg;
    }

    // =========================================================================
    // Torch
    // =========================================================================
    private static String setTorch(Activity a, boolean on) {
        if (Build.VERSION.SDK_INT < 23) {
            return "এই Android version-এ torch control করা যায় না।";
        }
        try {
            CameraManager cm = (CameraManager)
                    a.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return "Camera service পাওয়া যাচ্ছে না।";
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Boolean flash = ch.get(
                        CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) {
                    cm.setTorchMode(id, on);
                    torchOn = on;
                    return on ? "টর্চ জ্বালিয়ে দিলাম। 🔦"
                            : "টর্চ বন্ধ করে দিলাম।";
                }
            }
            return "এই ফোনে flash/torch পাওয়া যায়নি।";
        } catch (CameraAccessException e) {
            return "টর্চ চালু করা যায়নি — camera অন্য app ব্যবহার করছে হয়তো।";
        } catch (Exception e) {
            return "টর্চ চালু করা যায়নি।";
        }
    }

    // =========================================================================
    // Reminder parsing
    // =========================================================================
    private static String makeReminder(Activity a, String input, String q) {
        Integer mins = parseMinutes(q);
        if (mins == null || mins <= 0) {
            return "কত মিনিট পরে মনে করিয়ে দেবো, Hadi? "
                    + "যেমন: \"remind me in 10 minutes to drink water\"।";
        }
        String title = reminderTitle(input, q);
        long when = System.currentTimeMillis() + mins * 60_000L;
        long id = Schedule.add(a, title, when);
        if (id < 0) return "Reminder set করা যায়নি — সময়টা ঠিক করে বলো।";
        return "ঠিক আছে, " + mins + " মিনিট পরে ("
                + new SimpleDateFormat("hh:mm a", Locale.US).format(new Date(when))
                + ") মনে করিয়ে দেবো: " + title;
    }

    /** "10 minutes", "2 hours", "১০ মিনিট", "10 minute pore" -> minutes. */
    static Integer parseMinutes(String q) {
        String s = bnDigitsToAscii(q);
        Matcher m = Pattern.compile(
                "(\\d+)\\s*(hours?|hrs?|ghonta|ঘণ্টা|ঘন্টা)").matcher(s);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)) * 60; }
            catch (NumberFormatException ignored) {}
        }
        m = Pattern.compile("(\\d+)\\s*(minutes?|mins?|minute|মিনিট)")
                .matcher(s);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); }
            catch (NumberFormatException ignored) {}
        }
        // Bare number in a reminder/focus sentence means minutes.
        m = Pattern.compile("(\\d+)").matcher(s);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); }
            catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private static String reminderTitle(String input, String q) {
        String s = input.trim();
        // "... to drink water" / "... for medicine"
        Matcher m = Pattern.compile("(?i)\\b(?:to|for)\\s+(.+)$").matcher(s);
        if (m.find() && !m.group(1).trim().isEmpty()
                && !m.group(1).trim().equalsIgnoreCase("me")) {
            String t = m.group(1).trim();
            if (!t.toLowerCase(Locale.US).startsWith("remind")) return cap(t);
        }
        // Strip the command scaffolding, keep the rest as the title.
        String t = s;
        t = t.replaceAll("(?i)remind(er)?( me)?", " ");
        t = t.replaceAll("(?i)in \\d+\\s*(minutes?|mins?|hours?|hrs?)", " ");
        t = t.replaceAll("\\d+\\s*(মিনিট|ঘণ্টা|ঘন্টা)\\s*(পরে|পর)?", " ");
        t = t.replaceAll("(?i)\\d+\\s*(minute|minutes|min|hour|hours)\\s*(pore|por|later)?", " ");
        t = t.replace("মনে করিয়ে দিও", " ").replace("মনে করিয়ে দাও", " ")
                .replace("মনে করিয়ে", " ").replace("রিমাইন্ডার", " ");
        t = t.replaceAll("(?i)mone koriye dio|mone koriye dao|mone koriye", " ");
        t = t.replaceAll("\\s+", " ").trim()
                .replaceAll("^[\\s:,-]+", "").replaceAll("[\\s.!?।]+$", "");
        if (t.isEmpty() || t.equalsIgnoreCase("me")) return "Reminder";
        return cap(t);
    }

    // =========================================================================
    // Call a contact
    // =========================================================================
    private static String callContact(Activity a, String input, String q) {
        String name = input.trim();
        name = name.replaceAll("(?i)^call\\s+", "")
                .replaceAll("(?i)^phone\\s+", "")
                .replaceAll("(?i)\\s+call koro$", "")
                .replaceAll("(?i)\\s+phone koro$", "")
                .replace("কল করো", "").replace("ফোন করো", "").trim();
        if (name.isEmpty()) return "কাকে call করবো, Hadi? নামটা বলো।";

        // Direct number?
        String digits = name.replaceAll("[^0-9+]", "");
        if (digits.length() >= 6 && digits.length() >= name.replace(" ", "").length() - 1) {
            return dial(a, digits, digits);
        }

        if (a.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return "Contact খুঁজতে Contacts permission লাগবে — "
                    + "Permissions থেকে দিয়ে আবার বলো।";
        }

        String bestName = null;
        String bestNumber = null;
        int bestScore = 0;
        Cursor cur = null;
        try {
            cur = a.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null, null);
            if (cur != null) {
                String key = name.toLowerCase(Locale.US);
                while (cur.moveToNext()) {
                    String n = cur.getString(0);
                    String num = cur.getString(1);
                    if (n == null || num == null) continue;
                    String nl = n.toLowerCase(Locale.US);
                    int score = 0;
                    if (nl.equals(key)) score = 100;
                    else if (nl.startsWith(key)) score = 80;
                    else if (nl.contains(key)) score = 60;
                    else if (key.contains(nl) && nl.length() >= 3) score = 55;
                    else {
                        for (String w : key.split("\\s+")) {
                            if (w.length() >= 3 && nl.contains(w)) {
                                score = Math.max(score, 50);
                            }
                        }
                    }
                    if (score > bestScore) {
                        bestScore = score;
                        bestName = n;
                        bestNumber = num;
                    }
                }
            }
        } catch (Exception e) {
            return "Contacts পড়া যায়নি।";
        } finally {
            if (cur != null) cur.close();
        }

        if (bestName == null || bestScore < 50) {
            return "\"" + name + "\" নামে কোনো contact পেলাম না, Hadi।";
        }
        return dial(a, bestNumber, bestName);
    }

    private static String dial(Activity a, String number, String who) {
        boolean canCall = a.checkSelfPermission(Manifest.permission.CALL_PHONE)
                == PackageManager.PERMISSION_GRANTED;
        try {
            Intent i = new Intent(canCall ? Intent.ACTION_CALL
                    : Intent.ACTION_DIAL,
                    Uri.parse("tel:" + Uri.encode(number)));
            a.startActivity(i);
            return canCall ? who + "-কে call করছি… 📞"
                    : who + "-এর নম্বর dialer-এ তুলে দিলাম — "
                            + "call button চাপলেই যাবে। "
                            + "(সরাসরি call চাইলে Phone permission দাও।)";
        } catch (Exception e) {
            return "Call করা যায়নি — dialer পাওয়া যাচ্ছে না।";
        }
    }

    // =========================================================================
    // TTS
    // =========================================================================
    private static TextToSpeech tts;
    private static boolean ttsReady = false;
    private static String ttsPending;

    /** Speak aloud (Bangla voice if the phone has one, else English). */
    public static void speak(Context c, final String text) {
        if (c == null || text == null || text.trim().isEmpty()) return;
        final Context app = c.getApplicationContext();
        final String clean = text.replaceAll("[*#_`>]", "")
                .replace("\n", ". ").trim();
        synchronized (Reflex.class) {
            if (tts != null && ttsReady) {
                speakNow(clean);
                return;
            }
            ttsPending = clean;
            if (tts != null) return; // still initialising; pending will fire
            tts = new TextToSpeech(app, new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) {
                    synchronized (Reflex.class) {
                        if (status == TextToSpeech.SUCCESS && tts != null) {
                            int r = tts.setLanguage(new Locale("bn", "BD"));
                            if (r == TextToSpeech.LANG_MISSING_DATA
                                    || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                                tts.setLanguage(Locale.US);
                            }
                            tts.setSpeechRate(1.0f);
                            ttsReady = true;
                            if (ttsPending != null) {
                                speakNow(ttsPending);
                                ttsPending = null;
                            }
                        } else {
                            ttsPending = null;
                        }
                    }
                }
            });
        }
    }

    private static void speakNow(String text) {
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
            } else {
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null);
            }
        } catch (Exception ignored) {}
    }

    public static void stopSpeaking() {
        try {
            if (tts != null) tts.stop();
        } catch (Exception ignored) {}
    }

    // =========================================================================
    // Helpers
    // =========================================================================
    private static String normalize(String input) {
        return input.trim().toLowerCase(Locale.US)
                .replaceAll("[.!?।]+$", "").trim();
    }

    private static boolean isAny(String q, String... options) {
        for (String o : options) if (q.equals(o)) return true;
        return false;
    }

    private static boolean containsAny(String q, String... needles) {
        for (String n : needles) if (q.contains(n)) return true;
        return false;
    }

    private static String bnDigitsToAscii(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int k = 0; k < s.length(); k++) {
            char ch = s.charAt(k);
            if (ch >= '০' && ch <= '৯') sb.append((char) ('0' + (ch - '০')));
            else sb.append(ch);
        }
        return sb.toString();
    }

    private static String cap(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String firstLines(String s, int n) {
        String[] lines = s.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < Math.min(n, lines.length); k++) {
            if (k > 0) sb.append('\n');
            sb.append(lines[k]);
        }
        return sb.toString();
    }

    private static String storageAnswer(Activity a) {
        for (String line : DeviceInfo.summary(a).split("\n")) {
            if (line.contains("Storage")) return line.trim()
                    + "\nবিস্তারিত চাইলে \"organizer\" বলো।";
        }
        return DeviceInfo.summary(a);
    }

    /** Store lat/lon if the UI saved them, else Dhaka default. */
    private static double[] latLon(Context c) {
        double lat = parseDouble(Store.s(c, "lat",
                Store.s(c, "latitude", "")), 23.8103);
        double lon = parseDouble(Store.s(c, "lon",
                Store.s(c, "longitude", "")), 90.4125);
        return new double[]{lat, lon};
    }

    private static double parseDouble(String s, double def) {
        try {
            if (s == null || s.trim().isEmpty()) return def;
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // Kept for callers that prefer a list of what reflexes exist.
    public static List<String> capabilities() {
        List<String> out = new ArrayList<>();
        out.add("open app");
        out.add("torch");
        out.add("battery/storage/usage/device");
        out.add("time/date/prayer");
        out.add("reminder");
        out.add("call contact");
        out.add("focus");
        out.add("notifications/contacts/organizer");
        return out;
    }
}
