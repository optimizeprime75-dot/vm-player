package app.zenplay.player;

import java.util.HashMap;

/**
 * UI language: English by default, Bangla switchable in Settings.
 * t(key) for named labels; tr(banglaLiteral) translates legacy
 * Bangla string literals via the dictionary below. Emoji/symbols
 * are always stripped - the UI uses text labels and vector icons.
 */
public class Lang {
    public static String lang = "en";
    private static final HashMap<String, String[]> M = new HashMap<>();
    private static final HashMap<String, String> EN = new HashMap<>();
    private static final HashMap<String, String> SPECIAL_BN = new HashMap<>();
    private static void put(String k, String bn, String en) { M.put(k, new String[]{bn, en}); }
    static {
        put("video", "ভিডিও", "Video");
        put("music", "গান", "Music");
        put("online", "অনলাইন", "Online");
        put("settings", "সেটিংস", "Settings");
        put("search_video", "ভিডিও খুঁজুন…", "Search videos…");
        put("search_music", "গান বা শিল্পী খুঁজুন…", "Search songs or artists…");
        put("all", "সব", "All");
        put("favorites", "পছন্দ", "Favorites");
        put("continue", "চালিয়ে যান", "Continue");
        put("recent", "সাম্প্রতিক", "Recent");
        put("recently_added", "নতুন যোগ", "Recently Added");
        put("most_played", "বেশি চলা", "Most Played");
        put("folders", "ফোল্ডার", "Folders");
        put("playlists", "প্লেলিস্ট", "Playlists");
        put("albums", "অ্যালবাম", "Albums");
        put("artists", "শিল্পী", "Artists");
        put("genres", "ধারা", "Genres");
        put("sort", "সাজানো", "Sort");
        put("grid", "গ্রিড", "Grid");
        put("list", "লিস্ট", "List");
        put("videos_count", "টি ভিডিও", " videos");
        put("songs_count", "টি গান", " songs");
        put("no_video", "কোনো ভিডিও পাওয়া যায়নি।", "No videos found.");
        put("no_music", "কোনো গান পাওয়া যায়নি।", "No songs found.");
        put("play", "চালাও", "Play");
        put("pause", "থামাও", "Pause");
        put("prev", "আগের", "Previous");
        put("next", "পরের", "Next");
        put("back", "পেছনে", "Back");
        put("ok", "ঠিক আছে", "OK");
        put("cancel", "বাতিল", "Cancel");
        put("delete", "মুছুন", "Delete");
        // File management (v3.5): delete / open folder / rename.
        put("rename", "নাম বদলান", "Rename");
        put("delete_file_title", "ফাইলটি মুছবেন?", "Delete this file?");
        put("delete_files_title", "বেছে নেওয়া ফাইল মুছবেন?", "Delete selected files?");
        put("will_be_deleted", "ফোন থেকে মুছে যাবে। ফিরিয়ে আনা যাবে না।", "will be deleted from your phone. This cannot be undone.");
        put("selected_files", "বেছে নেওয়া ফাইল", "selected files");
        put("total_size", "মোট আকার", "Total size");
        put("file_deleted", "ফাইল মুছে গেছে", "File deleted");
        put("files_deleted", "ফাইল মুছে গেছে", "files deleted");
        put("could_not_be_deleted", "মোছা গেল না", "could not be deleted");
        put("delete_failed", "ফাইলটি মোছা গেল না", "Could not delete this file");
        put("delete_denied", "অনুমতি দেওয়া হয়নি, ফাইল মোছা হয়নি", "Permission denied, file was not deleted");
        put("select", "বেছে নিন", "Select");
        put("select_all", "সব বেছে নিন", "Select all");
        put("selected", "বেছে নেওয়া হয়েছে", "selected");
        put("open_folder", "ফোল্ডার খুলুন", "Open folder");
        put("choose_folder", "ফোল্ডার বেছে নিন", "Choose a folder");
        put("empty_folder", "এই ফোল্ডার খালি", "This folder is empty");
        put("folder_no_media", "এই ফোল্ডারে ভিডিও বা গান নেই", "No videos or songs in this folder");
        put("internal_storage", "ফোনের স্টোরেজ", "Internal storage");
        put("rename_file", "ফাইলের নাম বদলান", "Rename file");
        put("file_name", "ফাইলের নাম", "File name");
        put("renamed", "নাম বদলে গেছে", "Renamed");
        put("rename_failed", "ফাইলের নাম বদলানো গেল না", "Could not rename this file");
        put("name_empty", "নাম খালি রাখা যাবে না", "Name cannot be empty");
        put("name_invalid", "নামে এই চিহ্নগুলো থাকতে পারে না: / \\ : * ? \" < > |", "Name cannot contain these characters: / \\ : * ? \" < > |");
        put("name_exists", "এই নামে আরেকটা ফাইল আগেই আছে", "A file with this name already exists");
        put("name_same", "নাম আগেরটাই আছে", "Name is unchanged");
        put("extension_locked", "ফাইল যাতে ঠিকমতো চলে, শেষের অংশটা (extension) একই থাকবে", "The extension stays the same so the file keeps working");
        put("network_no_delete", "অনলাইন আইটেম সার্ভার থেকে মোছা যায় না", "Online items cannot be deleted from the server");
        put("remove_from_history", "ইতিহাস থেকে সরান", "Remove from history");
        put("removed_from_history", "ইতিহাস থেকে সরানো হলো", "Removed from history");
        put("grant_folder_hint", "লাইব্রেরি যেই ফাইল দেখতে পায় না, সেগুলো দেখতে একটা ফোল্ডারের অনুমতি দিন", "Grant a folder to browse files the library cannot see");
        put("items_count", "আইটেম", "items");
        put("delete_folder_media", "এই ফোল্ডারের সব মিডিয়া মুছুন", "Delete all media in this folder");
        put("videos_label", "ভিডিওসমূহ", "Videos");
        put("songs_label", "গানসমূহ", "Songs");
        put("rename_denied", "অনুমতি দেওয়া হয়নি, নাম বদল হয়নি", "Permission denied, name was not changed");
        put("create_playlist", "নতুন প্লেলিস্ট", "New Playlist");
        put("queue", "কিউ", "Queue");
        put("lyrics", "গানের কথা", "Lyrics");
        put("equalizer", "ইকুয়ালাইজার", "Equalizer");
        put("sleep", "স্লিপ টাইমার", "Sleep Timer");
        put("speed_pitch", "গতি / পিচ", "Speed/Pitch");
        put("brightness", "উজ্জ্বলতা", "Brightness");
        put("volume", "শব্দ", "Volume");
        // Sound boost (v3.6): volume past 100%, up to 200%.
        put("volume_boost", "শব্দ বুস্ট", "Volume boost");
        put("volume_boost_upto200", "200% পর্যন্ত", "Up to 200%");
        put("volume_boost_upto150", "150% পর্যন্ত", "Up to 150%");
        put("volume_boost_off", "বন্ধ (সর্বোচ্চ 100%)", "Off (maximum 100%)");
        put("volume_boost_summary", "শব্দ 100% পেরিয়ে 200% পর্যন্ত যাবে। আস্তে শোনা ভিডিও আর গান জোরে শোনা যাবে।", "Volume can go past 100% up to 200%. Quiet videos and songs get louder.");
        put("volume_boost_warning", "100%-এর ওপরে শব্দ বুস্ট হচ্ছে। জোরে অংশে একটু বিকৃতি আসতে পারে।", "Above 100% the sound is boosted. Loud parts may distort a little.");
        put("lock", "লক", "Lock");
        put("unlock", "আনলক", "Unlock");
        put("more", "আরো", "More");
        put("rotate", "স্ক্রিন ঘোরান", "Rotate screen");
        put("pip", "ছোট উইন্ডো (PiP)", "Picture in Picture");
        put("cast", "TV-তে পাঠান (Cast)", "Cast to TV");
        put("shuffle", "শাফল", "Shuffle");
        put("repeat", "রিপিট", "Repeat");
        put("subtitles", "সাবটাইটেল", "Subtitles");
        put("subtitle_lines", "সাবটাইটেল লাইন", "Subtitle lines");
        put("search_dialogue", "ডায়লগ খুঁজুন…", "Search dialogue…");
        put("back_to_current_line", "চলমান লাইনে ফিরুন", "Back to current line");
        put("lines", "লাইন", "lines");
        put("no_dialogue_found", "কোনো ডায়লগ পাওয়া যায়নি", "No dialogue found");
        put("video_engine", "ভিডিও ইঞ্জিন", "Video engine");
        // Built-in 4K upgrade (v3.3). Bangla side keeps only proper
        // nouns / format names (4K, HDR, decoder names).
        put("perf4k", "4K পারফরম্যান্স মোড", "4K performance mode");
        put("perf4k_auto", "Auto (4K ভিডিওতে নিজে চালু)", "Auto (on for 4K video)");
        put("perf4k_on", "সবসময় চালু", "Always on");
        put("perf4k_off", "বন্ধ", "Off");
        put("tunneling", "টানেলিং (4K, পরীক্ষামূলক)", "Tunneling (4K, experimental)");
        put("tunneling_summary", "কিছু ফোনে 4K আরও মসৃণ হয়; সমস্যা হলে বন্ধ রাখুন", "Smoother 4K on some phones; keep off if problems appear");
        put("decoder_hw", "হার্ডওয়্যার ডিকোডার", "Hardware decoder");
        put("decoder_sw", "সফটওয়্যার ডিকোডার", "Software decoder");
        put("dropped_frames", "বাদ পড়া ফ্রেম", "Dropped frames");
        put("buffered", "বাফার হয়েছে", "Buffered");
        put("engine_builtin_exo", "Built-in ইঞ্জিন (Media3 ExoPlayer, হার্ডওয়্যার ডিকোডিং)", "Built-in engine (Media3 ExoPlayer, hardware decoding)");
        put("hevc_power", "HEVC ভিডিও — Power ইঞ্জিনে (VLC) চালানো হচ্ছে", "HEVC video — playing in the Power engine (VLC)");
        // v4.0 Documents + own HEVC decoder.
        put("doc_documents", "নথিপত্র", "Documents");
        put("doc_search_hint", "নথি খুঁজুন…", "Search documents…");
        put("doc_open_file", "ফাইল খুলুন", "Open a file");
        put("doc_pdf", "PDF", "PDF");
        put("doc_html", "HTML", "HTML");
        put("doc_text", "লেখা", "Text");
        put("doc_loading", "নথি খোঁজা হচ্ছে…", "Loading documents…");
        put("doc_count_suffix", "নথি", "documents");
        put("doc_no_documents", "কোনো নথি পাওয়া যায়নি।", "No documents found.");
        put("doc_no_documents_hint", "এই ফোনের PDF, HTML ও লেখার ফাইল এখানে দেখা যাবে। + বোতাম দিয়ে নিজে ফাইল খুলেও পড়তে পারবেন।", "PDF, HTML and text files on this phone will appear here. You can also open a file yourself with the + button.");
        put("doc_no_recent", "সম্প্রতি খোলা কোনো নথি নেই।", "No recently opened documents.");
        put("doc_no_match", "খোঁজার সঙ্গে মিলে এমন নথি নেই।", "No documents match your search.");
        put("doc_sort_name_asc", "নাম (A থেকে Z)", "Name (A to Z)");
        put("doc_sort_name_desc", "নাম (Z থেকে A)", "Name (Z to A)");
        put("doc_sort_date_desc", "নতুন আগে", "Newest first");
        put("doc_sort_date_asc", "পুরোনো আগে", "Oldest first");
        put("doc_sort_size_desc", "বড় ফাইল আগে", "Largest first");
        put("doc_sort_size_asc", "ছোট ফাইল আগে", "Smallest first");
        put("doc_unsupported", "এই ধরনের ফাইল এখনো সমর্থিত নয়।", "This file type is not supported.");
        put("doc_open_failed", "ফাইলটি খোলা গেল না।", "Could not open this file.");
        put("doc_folder_unknown", "এই ফাইলের ফোল্ডার জানা নেই।", "The folder of this file is not known.");
        put("doc_share", "ভাগ করুন", "Share");
        put("doc_share_failed", "ফাইলটি ভাগ করা গেল না।", "Could not share this file.");
        put("doc_open_with", "অন্য অ্যাপে খুলুন", "Open with");
        put("doc_remove_recent", "সম্প্রতি থেকে সরান", "Remove from recent");
        put("doc_clear_recent", "সম্প্রতির তালিকা মুছুন", "Clear recent list");
        put("doc_recent_cleared", "সম্প্রতির তালিকা মোছা হলো", "Recent list cleared");
        put("doc_page", "পৃষ্ঠা", "Page");
        put("doc_go_to_page", "পৃষ্ঠায় যান", "Go to page");
        put("doc_page_hint", "পৃষ্ঠার নম্বর", "Page number");
        put("doc_page_invalid", "সঠিক পৃষ্ঠার নম্বর দিন।", "Enter a valid page number.");
        put("doc_prev_page", "আগের পৃষ্ঠা", "Previous page");
        put("doc_next_page", "পরের পৃষ্ঠা", "Next page");
        put("doc_thumbnails", "পৃষ্ঠার ছোট ছবি", "Page thumbnails");
        put("doc_night_mode", "রাতের মোড", "Night mode");
        put("doc_bookmark_add", "এই পৃষ্ঠা বুকমার্ক করুন", "Bookmark this page");
        put("doc_bookmark_remove", "বুকমার্ক সরান", "Remove bookmark");
        put("doc_bookmarked", "পৃষ্ঠা বুকমার্ক হলো", "Page bookmarked");
        put("doc_bookmark_removed", "বুকমার্ক সরানো হলো", "Bookmark removed");
        put("doc_bookmarks", "বুকমার্কসমূহ", "Bookmarks");
        put("doc_no_bookmarks", "এই নথিতে কোনো বুকমার্ক নেই।", "No bookmarks in this document.");
        put("doc_print", "ছাপান", "Print");
        put("doc_print_failed", "ছাপানো শুরু করা গেল না।", "Could not start printing.");
        put("doc_pdf_password", "এই PDF-এ পাসওয়ার্ড দেওয়া আছে। VM Player এখনো পাসওয়ার্ড দেওয়া PDF খুলতে পারে না।", "This PDF is password-protected. VM Player cannot open password-protected PDFs yet.");
        put("doc_pdf_corrupt", "এই PDF পড়া গেল না। ফাইলটি নষ্ট হতে পারে।", "This PDF could not be read. It may be damaged.");
        put("doc_pdf_empty", "এই PDF-এ কোনো পৃষ্ঠা নেই।", "This PDF has no pages.");
        put("doc_find", "খুঁজুন", "Find");
        put("doc_find_hint", "পৃষ্ঠায় খুঁজুন", "Find in page");
        put("doc_find_prev", "আগের মিল", "Previous match");
        put("doc_find_next", "পরের মিল", "Next match");
        put("doc_no_matches", "কোনো মিল পাওয়া যায়নি", "No matches found");
        put("doc_dark_mode", "অন্ধকার মোড", "Dark mode");
        put("doc_js", "JavaScript", "JavaScript");
        put("doc_js_off_hint", "সেভ করা পেজের জন্য বন্ধ রাখাই নিরাপদ", "Off is safer for saved pages");
        put("doc_js_on_hint", "চালু: পেজের স্ক্রিপ্ট চলবে", "On: page scripts will run");
        put("doc_zoom_in", "বড় করুন", "Zoom in");
        put("doc_zoom_out", "ছোট করুন", "Zoom out");
        put("doc_html_load_failed", "পেজটি লোড করা গেল না।", "This page could not be loaded.");
        put("doc_html_too_large", "এই HTML ফাইলটি এখানে খোলার জন্য খুব বড়।", "This HTML file is too large to open here.");
        put("doc_font_smaller", "লেখা ছোট করুন", "Smaller text");
        put("doc_font_bigger", "লেখা বড় করুন", "Bigger text");
        put("doc_line_wrap", "লাইন ভাঁজ করুন", "Line wrap");
        put("doc_text_truncated", "ফাইলটি বড়, তাই প্রথম অংশটুকুই দেখানো হচ্ছে।", "This file is large, so only the first part is shown.");
        put("doc_text_empty", "ফাইলটি খালি।", "This file is empty.");
        put("doc_rtf_note", "সাজানো অংশ বাদ দিয়ে শুধু লেখা দেখানো হচ্ছে।", "Formatting was removed; only the text is shown.");
        put("hevc_builtin", "HEVC ভিডিও — নিজস্ব decoder-এ চলছে", "HEVC video — playing with the built-in decoder");
        put("documents", "নথিপত্র", "Documents");
        put("tagline_docs", "ভিডিও, গান আর নথি এক app-এ", "Video, music and documents in one app");
        put("auto_switched_power", "এই ভিডিও Built-in প্লেয়ারে চলল না, Power ইঞ্জিনে (VLC) যাওয়া হয়েছে", "This video would not play in the Built-in player, switched to the Power engine (VLC)");
        put("switch_failed", "ইঞ্জিন বদলানো গেল না, আগের প্লেয়ারেই থাকলো", "Could not switch engine, staying in this player");
        put("load_subtitle_first", "আগে সাবটাইটেল ফাইল লোড করুন", "Load a subtitle file first");
        put("audio_track", "অডিও ট্র্যাক", "Audio track");
        put("background_audio", "ব্যাকগ্রাউন্ড অডিও", "Background audio");
        put("rewind", "পেছনে যান", "Rewind");
        put("forward", "সামনে যান", "Forward");
        put("playback_speed", "চালানোর গতি", "Playback speed");
        put("refresh", "আবার খুঁজুন", "Refresh");
        put("paste", "পেস্ট করুন", "Paste");
        put("save", "সেভ করুন", "Save");
        put("browse", "ফোল্ডার দেখুন", "Browse folders");
        put("find_dlna", "DLNA খুঁজুন", "Find DLNA");
        put("ab_repeat", "A-B রিপিট", "A-B Repeat");
        put("language", "ভাষা", "Language");
        put("report_problem", "সমস্যা জানান", "Report a problem");
        put("safe_mode", "নিরাপদ মোড: Power ইঞ্জিন আগেরবার ক্র্যাশ করেছিল, তাই বিল্ট-ইন প্লেয়ার চালু আছে। সেটিংস থেকে Power আবার চালু করতে পারবেন।", "Safe mode: the Power engine crashed last time, so the Built-in player is in use. You can re-enable Power in Settings.");
        put("no_song", "কোনো গান চলছে না।\nগানের ট্যাব থেকে একটা গান বেছে নিন।", "Nothing playing.\nPick a song from the Music tab.");
        // Album art editing (v2.7). Bangla side keeps only format /
        // platform proper nouns (MP3, FLAC, M4A, OGG, Android).
        put("set_album_art", "অ্যালবাম ছবি বসান", "Set album art");
        put("album_art", "অ্যালবাম ছবি", "Album art");
        put("change_picture", "ছবি বদলান", "Change picture");
        put("set_picture", "ছবি বসান", "Set picture");
        put("remove_picture", "ছবি সরান", "Remove picture");
        put("no_album_art", "কোনো অ্যালবাম ছবি নেই", "No album art");
        put("art_save_hint", "সেভ না করা পর্যন্ত ছবি বদলাবে না।", "The picture changes only when you save.");
        put("art_remove_title", "অ্যালবাম ছবি সরাবেন?", "Remove album art?");
        put("art_remove_msg", "গানের ফাইল থেকে ছবি মুছে যাবে। সেভ করলে তবেই বদল হবে।", "The picture will be removed from the song file when you save.");
        put("art_saved", "অ্যালবাম ছবি সেভ হলো", "Album art saved");
        put("art_removed", "অ্যালবাম ছবি সরানো হলো", "Album art removed");
        put("art_save_failed", "ছবি সেভ হয়নি, আসল ফাইল আগের মতোই আছে।", "Picture not saved, original file unchanged.");
        put("art_unsupported", "এই ফরম্যাটে অ্যালবাম ছবি বসানো যায় না। MP3, FLAC, M4A বা OGG গানে হবে।", "Album art cannot be set for this format. Use an MP3, FLAC, M4A or OGG song.");
        put("art_api", "অ্যালবাম ছবি বসাতে Android 8 বা তার নতুন সংস্করণ লাগবে।", "Setting album art needs Android 8 or newer.");
        put("art_pick_failed", "ছবি পড়া গেল না, অন্য ছবি বেছে নিন।", "Could not read that picture, choose another.");
        put("art_no_change", "ছবিতে কোনো বদল করা হয়নি।", "No picture change to save.");
        put("art_reading", "অ্যালবাম ছবি পড়া হচ্ছে…", "Reading album art…");
        put("art_saving", "অ্যালবাম ছবি সেভ হচ্ছে…", "Saving album art…");
        put("art_permission_denied", "অনুমতি দেওয়া হয়নি, ছবি বদল হয়নি।", "Permission denied, picture unchanged.");
        put("art_readonly", "এই ফাইলে লেখার অনুমতি নেই, ছবি বদলানো গেল না।", "No write permission for this file, picture could not be changed.");
        put("art_verify_failed", "ছবি যাচাই মিলল না", "Picture verification failed");
        put("reason", "কারণ: ", "Reason: ");
        put("tag_read_failed", "তথ্য পড়া গেল না: ", "Could not read tags: ");
        put("permission_screen_failed", "অনুমতির পর্দা খোলা গেল না", "Could not open permission screen");
        put("file_write_failed", "ফাইলে লেখা গেল না", "Could not write file");
        // Network download (v2.7). Bangla side keeps only protocol /
        // platform proper nouns (SMB, VM Player).
        put("download", "ডাউনলোড", "Download");
        put("downloads", "ডাউনলোডসমূহ", "Downloads");
        put("downloading", "ডাউনলোড হচ্ছে", "Downloading");
        put("download_started", "ডাউনলোড শুরু হলো", "Download started");
        put("download_complete", "ডাউনলোড শেষ হলো", "Download complete");
        put("download_failed", "ডাউনলোড হয়নি", "Download failed");
        put("download_cancelled", "ডাউনলোড বাতিল হলো", "Download cancelled");
        put("download_waiting", "অপেক্ষায় আছে", "Waiting");
        put("retry", "আবার চেষ্টা করুন", "Retry");
        put("copy_link", "লিংক কপি করুন", "Copy link");
        put("open", "খুলুন", "Open");
        put("tap_to_play", "চাপ দিয়ে চালান", "Tap to play");
        put("smb_download_unsupported", "SMB থেকে ডাউনলোড এখনো হয় না, সরাসরি চালিয়ে দেখুন।", "SMB download is not supported yet, stream it instead.");
        put("stream_download_unsupported", "এই লাইভ স্ট্রিম ডাউনলোড করা যায় না, সরাসরি চালিয়ে দেখুন।", "This live stream cannot be downloaded, stream it instead.");
        put("download_unsupported_link", "এই লিংক ডাউনলোড করা যায় না। সরাসরি ফাইলের লিংক দিন।", "This link cannot be downloaded. Give a direct file link.");
        put("already_downloading", "এই ফাইলটি ইতিমধ্যে ডাউনলোড হচ্ছে", "This file is already downloading");
        put("no_downloads", "কোনো ডাউনলোড নেই। নেটওয়ার্ক ফোল্ডার বা অনলাইন লিংক থেকে ডাউনলোড করুন।", "No downloads yet. Download from a network folder or an online link.");
        put("saved_in_downloads", "ডাউনলোড ফোল্ডারে সেভ হলো", "Saved in the Download folder");
        put("delete_download_title", "ডাউনলোড করা ফাইল মুছবেন?", "Delete downloaded file?");
        put("delete_download_msg", "ফাইলটি ফোন থেকে মুছে যাবে।", "The file will be deleted from this phone.");
        put("download_deleted", "ডাউনলোড করা ফাইল মোছা হলো", "Downloaded file deleted");
        put("download_delete_failed", "ফাইল মোছা গেল না", "Could not delete the file");
        put("download_file_missing", "ফাইলটি আর পাওয়া যাচ্ছে না", "The file is no longer available");
        put("download_channel_desc", "ডাউনলোডের অগ্রগতি ও ফলাফল", "Download progress and results");
        // In-app update check (v3.1). Bangla side keeps only proper
        // nouns (VM Player, GitHub, Android).
        put("check_updates", "আপডেট চেক করুন", "Check for updates");
        put("auto_update_check", "নিজে নিজে আপডেট চেক করুন", "Check updates automatically");
        put("auto_update_summary", "দিনে একবার, নতুন সংস্করণ এলেই শুধু জানাবে", "Once a day, only tells you when a new version is out");
        put("checking_updates", "আপডেট চেক করা হচ্ছে…", "Checking for updates…");
        put("up_to_date", "আপনার কাছে সবচেয়ে নতুন সংস্করণটাই আছে", "You already have the latest version");
        put("update_available", "নতুন সংস্করণ এসেছে", "Update available");
        put("update_current", "এখনকার সংস্করণ: ", "Current version: ");
        put("update_new", "নতুন সংস্করণ: ", "New version: ");
        put("update_size", "আকার: ", "Size: ");
        put("download_install", "ডাউনলোড করে বসান", "Download and install");
        put("later", "পরে", "Later");
        put("update_downloading", "নতুন সংস্করণ ডাউনলোড হচ্ছে…", "Downloading the update…");
        put("update_verifying", "ডাউনলোড যাচাই করা হচ্ছে…", "Verifying the download…");
        put("update_no_internet", "ইন্টারনেট পাওয়া যাচ্ছে না। সংযোগ দেখে আবার চেষ্টা করুন।", "No internet connection. Check your connection and try again.");
        put("update_rate_limited", "অনেকবার চেক করা হয়েছে, কিছুক্ষণ পরে আবার চেষ্টা করুন।", "Too many checks for now, please try again later.");
        // v4.0.9: subtitle drag + update rate-limit clarity.
        put("subtitle_hold_to_move", "সাবটাইটেল সরাতে চেপে ধরে রাখুন…", "Keep holding to move the subtitle…");
        put("subtitle_drag_move", "সাবটাইটেল টেনে সরান", "Drag the subtitle to move it");
        put("subtitle_reset_position", "সাবটাইটেলের অবস্থান আগের মতো করুন", "Reset subtitle position");
        // v4.2.9: custom subtitle delay (no presets).
        put("subtitle_delay_hint", "+ বা - চাপুন (ধরে রাখলে দ্রুত), অথবা নিচে মান লিখুন", "Tap + or - (hold for faster), or type a value below");
        put("subtitle_delay_type_hint", "সেকেন্ডে লিখুন, যেমন 2.5 বা -1.25", "Type in seconds, for example 2.5 or -1.25");
        put("subtitle_delay_apply", "বসান", "Apply");
        put("subtitle_delay_reset", "রিসেট (0s)", "Reset (0s)");
        put("subtitle_delay_invalid", "ভুল মান, আগের delay-ই থাকল", "Invalid value, delay unchanged");
        put("update_rate_retry", "GitHub এখন আপডেট চেক সীমিত করেছে। প্রায় %d মিনিট পরে আবার চেষ্টা করুন, অথবা releases পেজ খুলুন।", "GitHub is limiting update checks right now. Try again in about %d minutes, or open the releases page.");
        put("open_releases_page", "Releases পেজ খুলুন", "Open releases page");
        put("update_check_failed", "আপডেট চেক করা গেল না। আবার চেষ্টা করুন।", "Could not check for updates. Please try again.");
        put("update_no_apk", "নতুন সংস্করণের ফাইল পাওয়া গেল না।", "The update file was not found.");
        put("update_download_failed", "আপডেট ডাউনলোড হয়নি। আবার চেষ্টা করুন।", "The update download failed. Please try again.");
        put("update_verify_failed", "ডাউনলোড করা ফাইল যাচাই মেলেনি, তাই বসানো হয়নি। আবার চেষ্টা করুন।", "The downloaded file did not pass verification, so it was not installed. Please try again.");
        put("update_install_permission", "আপডেট বসাতে Android-এর অনুমতি লাগবে। পরের পর্দায় VM Player-এর জন্য অনুমতি চালু করে ফিরে আসুন, তারপর আবার চেষ্টা করুন।", "Installing the update needs Android permission. Allow it for VM Player on the next screen, come back, and try again.");
        put("open_settings", "সেটিংস খুলুন", "Open settings");
        put("install_now", "এখন বসান", "Install now");
        put("update_ready", "আপডেট তৈরি, বসানোর জন্য তৈরি", "Update downloaded and ready to install");
        EN.put("রঙের ধরন", "Hue");
        EN.put("রঙের গাঢ়তা", "Saturation");
        EN.put("(VLC-র engine) — software decoding,", "(VLC engine) — software decoding, ");
        EN.put("(app-এর private জায়গায়)। অন্য কারো হাতে ফোন দিলে সাবধান।", "(in the app private storage). Be careful when handing your phone to someone else.");
        EN.put("(অন্য player-এও দেখা যাবে)। খালি রাখলে ওই তথ্য মুছে যাবে।", "(visible in other players too). Leave empty to clear that field. ");
        EN.put("(চালু)", "(on)");
        EN.put("(বাকি", "(remaining ");
        EN.put("বাকি ", "remaining ");
        EN.put("ফ্রেম পেছনে • ফ্রেম সামনে", "Frame back / Frame forward");
        EN.put("v2.2 বা তার পরের version। Power engine-এর native library", "v2.2 or later. The Power engine native library ");
        EN.put("(স্বাভাবিক)", "(normal)");
        EN.put(", B বসান", ", set B");
        EN.put(".lrc ফাইল বাছুন", "Choose .lrc file");
        EN.put("A বসানো হলো — এবার B বসান", "A set — now set B");
        EN.put("A বসানো হলো:", "A set: ");
        EN.put("A-B Repeat (একই অংশ বারবার)", "A-B Repeat (loop a section)");
        EN.put("A-B Repeat বন্ধ", "A-B Repeat off");
        EN.put("A-B চালু:", "A-B on: ");
        EN.put("A-B বন্ধ করুন", "Turn off A-B");
        EN.put("A-B বন্ধ করুন (এখন", "Turn off A-B (now ");
        EN.put("AAudio (নতুন ফোনে কম delay)", "AAudio (lower delay on newer phones)");
        EN.put("About ও সমস্যা জানানো", "About and report a problem");
        EN.put("Android অনুমতি চাইলে Allow করুন।", "Tap Allow if Android asks for permission.");
        EN.put("App Lock চালু হলো", "App Lock turned on");
        EN.put("App Lock বন্ধ করুন", "Turn off App Lock");
        EN.put("App Lock বন্ধ হলো", "App Lock turned off");
        EN.put("App lock চালু আছে। PIN দিন।", "App Lock is on. Enter your PIN.");
        EN.put("App খুললে প্রথমে:", "Open app on: ");
        EN.put("Auto (hardware আগে)", "Auto (hardware first)");
        EN.put("Auto (ভিডিও অনুযায়ী)", "Auto (match video)");
        EN.put("Auto — Built-in আগে, সমস্যা হলে Power (VLC) (সেরা)", "Auto — Built-in first, Power (VLC) if there is a problem (best)");
        EN.put("B বসানো হয়নি", "B is not set");
        EN.put("B, A-এর পরে হতে হবে", "B must be after A");
        EN.put("Backup ও Restore", "Backup and Restore");
        EN.put("Backup থেকে Restore করুন", "Restore from backup");
        EN.put("Backup সেভ করা গেল না", "Could not save backup");
        EN.put("Backup সেভ হলো", "Backup saved");
        EN.put("Bookmark (এই জায়গা মনে রাখুন)", "Bookmark (remember this position)");
        EN.put("Bookmark মুছুন…", "Delete bookmark…");
        EN.put("Bookmark মোছা হলো", "Bookmark deleted");
        EN.put("Bookmark যোগ হলো:", "Bookmark added: ");
        EN.put("Built-in player দিয়ে চালান", "Play with Built-in player");
        EN.put("Built-in — হালকা, ফোনের নিজের player", "Built-in — light, phone system player");
        EN.put("Cache পরিষ্কার করুন (", "Clear cache (");
        EN.put("Cache পরিষ্কার হলো", "Cache cleared");
        EN.put("Cast (TV-তে পাঠান)", "Cast (send to TV)");
        EN.put("Cast খোঁজা শুরু করা গেল না:", "Could not start Cast search: ");
        EN.put("Cast চালু:", "Casting to: ");
        EN.put("Cast — কোথায় চলবে?", "Cast — play where?");
        EN.put("Crash log (শুধু এই ফোনে আছে)", "Crash log (only on this phone)");
        EN.put("Crash log দেখুন", "View crash log");
        EN.put("Crash log পাঠান", "Send crash log");
        EN.put("Crash log পাঠান (নিজে বেছে পাঠাবেন)", "Send crash log (you choose where)");
        EN.put("Crash log মুছুন", "Delete crash log");
        EN.put("Crash log মোছা হলো", "Crash log deleted");
        EN.put("Crossfade চালু থাকলে gapless-এর বদলে crossfade হবে।", "With crossfade on, songs blend instead of gapless playback.");
        EN.put("DLNA / Network খুঁজুন", "Find DLNA / Network");
        EN.put("DLNA খুঁজুন", "Find DLNA");
        EN.put("Delay বসানো গেল না", "Could not set delay");
        EN.put("Double tap-এ এগোনো/পেছানো:", "Double-tap seek: ");
        EN.put("Engine এখনো তৈরি হয়নি", "Engine is not ready yet");
        EN.put("Equalizer চালু", "Equalizer on");
        EN.put("FTP-তেও ফোল্ডার পড়া গেল না", "Could not read the folder over FTP either");
        EN.put("Auto (full screen)", "Auto (full screen)");
        EN.put("Auto — landscape-এ full screen", "Auto — full screen in landscape");
        EN.put("Fill (screen ভরাট)", "Fill (cover screen)");
        EN.put("Fill — screen ভরাট (কিনারা কাটতে পারে)", "Fill — cover screen (edges may crop)");
        EN.put("Fit (আসল অনুপাত)", "Fit (original ratio)");
        EN.put("Fit — আসল অনুপাত", "Fit — original ratio");
        EN.put("Gesture (ভিডিও player)", "Gestures (video player)");
        EN.put("Hardware decoding (battery কম)", "Hardware decoding (less battery)");
        EN.put("History ও Cache", "History and Cache");
        EN.put("History পাঠান", "Send history");
        EN.put("History মোছা হলো", "History cleared");
        EN.put("Home সাজানো", "Customize Home");
        EN.put("MKV/AVI/FLV/WMA/AC3/DTSসহ প্রায় সব format, SMB/FTP/RTSP, Cast।\n", "Almost every format incl. MKV/AVI/FLV/WMA/AC3/DTS, SMB/FTP/RTSP, Cast.\n");
        EN.put("Network location সেভ করুন", "Save network location");
        EN.put("Network ফোল্ডার", "Network folder");
        EN.put("OpenSL ES (পুরোনো ফোনে ভালো)", "OpenSL ES (better on older phones)");
        EN.put("PASV হয়নি:", "PASV failed: ");
        EN.put("PIN কমপক্ষে 4 সংখ্যার হতে হবে", "PIN must be at least 4 digits");
        EN.put("PIN দিয়ে App Lock চালু করুন", "Turn on App Lock with a PIN");
        EN.put("PIN বদলান", "Change PIN");
        EN.put("PIN সেট করুন", "Set PIN");
        EN.put("Permission ছাড়া ফোনের ভিডিও/গান দেখানো যাবে না। অনলাইন link তবু চলবে।", "Without permission, videos and songs on this phone cannot be shown. Online links still work.");
        EN.put("Permission দিন", "Grant permission");
        EN.put("Permission না দিলেও নিচের অনলাইন tab থেকে link চালাতে পারবেন।", "Even without permission, you can play links from the Online tab below.");
        EN.put("Phone ঘোরালে ঘুরবে", "Rotate with phone");
        EN.put("Playlist খালি", "Playlist is empty");
        EN.put("Playlist চালাও", "Play playlist");
        EN.put("Playlist মুছবেন?", "Delete playlist?");
        EN.put("Playlist মুছুন", "Delete playlist");
        EN.put("Playlist-এ যোগ করুন", "Add to playlist");
        EN.put("Playlist-এ যোগ হলো", "Added to playlist");
        EN.put("Playlist-এর নাম", "Playlist name");
        EN.put("Power engine চালু করা গেল না:", "Could not start Power engine: ");
        EN.put("Power engine চালু হচ্ছে…", "Starting Power engine…");
        EN.put("Power engine সমস্যা", "Power engine problem");
        EN.put("Power engine • কোনো জোর করে বিজ্ঞাপন নেই • Offline friendly", "Power engine • No forced ads • Offline friendly");
        EN.put("Power engine-এ MKV/AVI/FLV/WMA/AC3/DTS ও SMB/FTP/RTSP link চলবে।", "Power engine plays MKV/AVI/FLV/WMA/AC3/DTS and SMB/FTP/RTSP links. ");
        EN.put("Power engine-এ SMB / FTP / RTSP link-ও চলবে, যেমন:\n", "Power engine also plays SMB / FTP / RTSP links, e.g.\n");
        EN.put("Power engine-এ screenshot নেওয়া গেল না", "Could not take screenshot in Power engine");
        EN.put("Power engine-এ চলল না, Built-in player দিয়ে চেষ্টা হচ্ছে…", "Power engine could not play it, trying Built-in player…");
        EN.put("Power engine-এ চালু হলো না, Built-in player দিয়ে চেষ্টা হচ্ছে…", "Power engine did not start, trying Built-in player…");
        EN.put("Power engine-এ পাওয়া যায়নি — সরাসরি FTP দিয়ে চেষ্টা হচ্ছে…", "Not found via Power engine — trying direct FTP…");
        EN.put("Power engine-এও এই ফাইল/link চলল না। কারণ হতে পারে:\n", "This file/link did not play in Power engine either. Possible reasons:\n");
        EN.put("Power — সব format/codec (VLC engine)", "Power — all formats/codecs (VLC engine)");
        EN.put("এটাই ডিফল্ট; Auto mode-এ সমস্যা হলে নিজে Power engine-এ যাবে।\n", "This is the default; in Auto mode a problem switches to the Power engine by itself.\n");
        EN.put("Preset বদল হলো — band দেখতে dialog আবার খুলুন", "Preset changed — reopen the dialog to see bands");
        EN.put("Queue (চাপ দিলে সেই গান, লম্বা চাপে সরান)", "Queue (tap to play, long-press to remove)");
        EN.put("Queue খালি", "Queue is empty");
        EN.put("Queue-এর শেষে যোগ করুন", "Add to end of queue");
        EN.put("Queue-তে যোগ হলো", "Added to queue");
        EN.put("Restore হলো", "Restored");
        EN.put("SMB/FTP server-এর ঠিকানা বসিয়ে চাপলে ফোল্ডার ঘুরে ঘুরে", "Enter an SMB/FTP server address and tap Browse to explore folders and ");
        EN.put("Screen lock হলো — খুলতে চাপুন", "Screen locked — tap Unlock to open");
        EN.put("Screenshot নিন", "Take screenshot");
        EN.put("Screenshot নেওয়া গেল না", "Could not take screenshot");
        EN.put("Screenshot নেওয়ার মতো ভিডিও নেই", "No video to screenshot");
        EN.put("Screenshot সেভ করা গেল না", "Could not save screenshot");
        EN.put("Screenshot সেভ হলো:", "Screenshot saved: ");
        EN.put("Settings + Playlist + পছন্দ Backup নিন (JSON)", "Back up Settings + Playlists + Favorites (JSON)");
        EN.put("Settings থেকে দিন", "Grant it from Settings");
        EN.put("Share করা গেল না", "Could not share");
        EN.put("Share করুন", "Share");
        EN.put("Size বড় আগে", "Largest first");
        EN.put("Size বদলান", "Change size");
        EN.put("Sleep timer (বাকি", "Sleep timer (remaining ");
        EN.put("Sleep timer বন্ধ", "Sleep timer off");
        EN.put("Sleep timer: গান থামলো", "Sleep timer: music stopped");
        EN.put("Sleep timer: ভিডিও থামলো", "Sleep timer: video stopped");
        EN.put("Software decoding (সব codec, battery বেশি)", "Software decoding (all codecs, more battery)");
        EN.put("Speed ও Pitch", "Speed and Pitch");
        EN.put("Speed বেছে নিন", "Choose speed");
        EN.put("Stretch — টেনে ভরাট", "Stretch — fill screen");
        EN.put("Subtitle delay (subtitle দেরিতে/আগে দেখানো)", "Subtitle delay (show earlier/later)");
        EN.put("Subtitle delay (লেখা আগে/পরে)", "Subtitle delay (text earlier/later)");
        EN.put("Subtitle delay বদলান", "Change subtitle delay");
        EN.put("Subtitle size/রঙ/অবস্থান", "Subtitle size / color / position");
        EN.put("Subtitle অবস্থান:", "Subtitle position: ");
        EN.put("Subtitle চালু হলো", "Subtitles on");
        EN.put("Subtitle চালু হলো (", "Subtitles on (");
        EN.put("Subtitle চালু:", "Subtitles on: ");
        EN.put("Subtitle ফাইল থেকে নিন (.srt/.ass/.ssa/.vtt)", "Load subtitle file (.srt/.ass/.ssa/.vtt)");
        EN.put("Subtitle বন্ধ", "Subtitles off");
        EN.put("Subtitle রঙ:", "Subtitle color: ");
        EN.put("Subtitle লেখার size:", "Subtitle text size: ");
        EN.put("TV / Cast device খোঁজা হচ্ছে… (একই Wi-Fi-তে থাকতে হবে)", "Searching for TV / Cast devices… (must be on same Wi-Fi)");
        EN.put("Tag পড়া গেল না:", "Could not read tags: ");
        EN.put("Tag সেভ হচ্ছে…", "Saving tags…");
        EN.put("Tag সেভ হয়নি, আসল ফাইল আগের মতোই আছে।\nকারণ:", "Tags not saved, original file unchanged.\nReason: ");
        EN.put("Tag সেভ হলো (ফাইলের ভেতরেই)", "Tags saved (inside the file)");
        EN.put("Theme / রঙ", "Theme / Color");
        EN.put("Track নম্বর", "Track number");
        EN.put("Virtualizer (surround ভাব)", "Virtualizer (surround effect)");
        EN.put("YouTube/Facebook পেজের link চলবে না — সরাসরি media link লাগবে।", "YouTube/Facebook page links will not play — a direct media link is needed.");
        EN.put("VM Player চলছে", "VM Player is playing");
        EN.put("VM Player ভিডিও অডিও", "VM Player video audio");
        EN.put("VM Player সম্পর্কে", "About VM Player");
        EN.put("VM Player সম্পর্কে (version, engine, license)", "About VM Player (version, engine, licenses)");
        EN.put("Zoom reset (pinch করে zoom করুন)", "Reset zoom (pinch to zoom)");
        EN.put("\n(আপনার ভিডিও/গান ফাইল এর মধ্যে ধরা হয়নি)", "\n(your video/song files are not counted here)");
        EN.put("\nApp-এর নিজের ফাইল (settings/playlist/crash log):", "\nApp files (settings/playlists/crash log): ");
        EN.put("\nBuilt-in player দিয়ে চেষ্টা হচ্ছে…", "\nTrying Built-in player…");
        EN.put("\n\n link-এর ভেতরে password থাকলে সেটা এই ফোনেই সেভ থাকবে", "\n\nWarning: if the link contains a password, it will be saved on this phone ");
        EN.put("\nকারণ:", "\nReason: ");
        EN.put("\nবাইরের app ফোল্ডার:", "\nExternal app folder: ");
        EN.put("\nশুধু নাম বদলাতে চাইলে আবার চেষ্টা করুন।", "\nTry again if you only want to rename.");
        EN.put("\n• server চালু ও একই Wi-Fi-তে আছে তো?", "\n• Is the server on and on the same Wi-Fi?");
        EN.put("\n• user/password ঠিক আছে তো?", "\n• Are the user/password correct?");
        EN.put("https://… link বসান", "Paste an https://… link");
        EN.put("link কপি করুন", "Copy link");
        EN.put("link কপি হলো", "Link copied");
        EN.put("link মুছবেন?", "Delete link?");
        EN.put("login হয়নি:", "Login failed: ");
        EN.put("notification থেকে নিয়ন্ত্রণ করা যাবে", "you can control it from the notification");
        EN.put("private জায়গায় সেভ থাকে।", "saved in private storage.");
        EN.put("s (বদলান)", "s (change)");
        EN.put("server সাড়া দিচ্ছে না", "Server is not responding");
        EN.put("share করলেই কেবল বাইরে যাবে।\n", "it only leaves the phone if you share it.\n");
        EN.put("tag যাচাই মিলল না (", "Tag verification failed (");
        EN.put("v2.1 বা তার পরের version। Power engine-এর native library", "v2.1 or later. The Power engine native library ");
        EN.put("অজানা", "Unknown");
        EN.put("অজানা অ্যালবাম", "Unknown album");
        EN.put("অজানা ফোল্ডার", "Unknown folder");
        EN.put("অজানা শিল্পী", "Unknown artist");
        EN.put("অডিও", "Audio ");
        EN.put("অডিও sync delay", "Audio sync delay");
        EN.put("অডিও sync delay (শব্দ আগে/পরে)", "Audio sync delay (sound earlier/later)");
        EN.put("অডিও track পাওয়া যায়নি", "No audio track found");
        EN.put("অডিও track:", "Audio track: ");
        EN.put("অডিও বদল হলো:", "Audio changed: ");
        EN.put("অডিও ভাষা বেছে নিন (Dual Audio)", "Choose audio language (Dual Audio)");
        EN.put("অনলাইন", "Online");
        EN.put("অনলাইন tab থেকে smb://… বসিয়ে ঘুরতে পারবেন।", "You can browse by entering smb://… in the Online tab.");
        EN.put("অনুমতি দেওয়া হয়নি, tag বদল হয়নি", "Permission denied, tags unchanged");
        EN.put("অনুমতি দেওয়া হয়নি, তথ্য বদল হয়নি", "Permission denied, info unchanged");
        EN.put("অনুমতির screen খোলা গেল না", "Could not open permission screen");
        EN.put("অন্য ফাইল বা সঠিক সরাসরি link দিয়ে চেষ্টা করুন।", "Try another file or a correct direct link.");
        EN.put("অবস্থান বদলান (ওপরে/নিচে)", "Change position (top/bottom)");
        EN.put("অর্ধেক দেখা ভিডিও নেই। ভিডিও মাঝপথে থামালে এখানে আসবে।", "No partly watched videos. Videos you stop midway will appear here.");
        EN.put("অ্যালবাম", "Albums");
        EN.put("অ্যালবাম (Album)", "Album");
        EN.put("অ্যালবাম:", "Album: ");
        EN.put("আকাশি", "Sky");
        EN.put("আগে A বসান", "Set A first");
        EN.put("আগে LGPL-এর শর্ত (license notice রাখা, library-র source পাওয়ার", "first meet LGPL terms (keep license notices, provide library source ");
        EN.put("আগে SMB/FTP server-এর ঠিকানা বসান, যেমন smb://192.168.0.10/Movies/", "First enter an SMB/FTP server address, e.g. smb://192.168.0.10/Movies/");
        EN.put("আগে একটা link বসান", "Enter a link first");
        EN.put("আগে একটা গান চালান", "Play a song first");
        EN.put("আগে একটা গান চালান, তারপর Equalizer খুলুন", "Play a song first, then open Equalizer");
        EN.put("আগে ওপরে একটা link বসান", "Enter a link above first");
        EN.put("আগে গান চালান", "Play a song first");
        EN.put("আগের", "Previous");
        EN.put("আগের link গুলো (চাপ দিলে চলবে, লম্বা চাপে মুছবে)", "Recent links (tap to play, long-press to delete)");
        EN.put("আছে কিনা দেখুন, তারপর চাপুন। সরাসরি ঠিকানা জানা থাকলে", "check it is on, then tap Refresh. If you know the direct address, ");
        EN.put("আড়াআড়ি (horizontal) swipe করে seek", "Horizontal swipe to seek");
        EN.put("আপনার ফোনের ভিডিও আর গান দেখাতে VM Player-এর media permission লাগবে।\n\n", "VM Player needs media permission to show videos and songs on your phone.\n\n");
        EN.put("আবার চেষ্টা", "Try again");
        EN.put("আমার Playlist", "My Playlist");
        EN.put("আরো", "More");
        EN.put("আরো option", "More options");
        EN.put("আরো option Power engine", "More options — Power engine");
        EN.put("এই Android version-এ screenshot সমর্থিত নয়", "Screenshot is not supported on this Android version");
        EN.put("এই app কখনো public করা হলে (Play Store / public download / বিক্রি)", "If this app is ever made public (Play Store / public download / sale), ");
        EN.put("এই device-এ Cast করা গেল না", "Could not cast to this device");
        EN.put("এই license-এর অধীনে ব্যবহৃত।\n", "used under this license.\n");
        EN.put("এই link সেভ করে রাখুন (Network location)", "Save this link (network location)");
        EN.put("এই permission শুধু ফোনের ভিডিও/গানের list দেখার জন্য — কোনো ফাইল কোথাও পাঠানো হয় না।", "This permission is only to list videos/songs on your phone — no file is sent anywhere.");
        EN.put("এই playlist খালি। কোনো আইটেমে লম্বা চাপ দিয়ে playlist-এ যোগ করুন।", "This playlist is empty. Long-press an item to add it to a playlist.");
        EN.put("এই playlist থেকে সরান", "Remove from this playlist");
        EN.put("এই subtitle চালানো গেল না", "Could not load this subtitle");
        EN.put("এই subtitle ফাইল চালানো গেল না", "Could not load this subtitle file");
        EN.put("এই অডিও track চালানো গেল না", "Could not play this audio track");
        EN.put("এই গানের পাশে একই নামের .lrc ফাইল পাওয়া যায়নি।\n", "No .lrc file with the same name was found next to this song.\n");
        EN.put("এই ধারায় কোনো গান পাওয়া যায়নি।", "No songs found in this genre.");
        EN.put("এই ফাইল VM Player backup নয়", "This file is not a VM Player backup");
        EN.put("এই ফাইল থেকে lyrics পড়া গেল না (.lrc দিন)", "Could not read lyrics from this file (give a .lrc)");
        EN.put("এই ফাইল থেকে subtitle পড়া গেল না (.srt/.ass/.ssa/.vtt ফাইল দিন)", "Could not read subtitles from this file (give .srt/.ass/.ssa/.vtt)");
        EN.put("এই ফাইল/link এই ফোনে চলছে না। কারণ হতে পারে:\n", "This file/link does not play on this phone. Possible reasons:\n");
        EN.put("এই ফাইলটি চালানো গেল না (codec সমর্থিত নয় হতে পারে)", "Could not play this file (codec may be unsupported)");
        EN.put("এই ফোনে PiP চালু করা গেল না", "Could not start PiP on this phone");
        EN.put("এই ফোনেই চলবে", "Playing on this phone");
        EN.put("এই ফোনেই চালান", "Play on this phone");
        EN.put("এই ফোল্ডার লুকান", "Hide this folder");
        EN.put("এই ফোল্ডার লুকান (", "Hide this folder (");
        EN.put("এই ফোল্ডারে কিছু পাওয়া গেল না \n", "Nothing found in this folder\n");
        EN.put("এই ভিডিওতে আলাদা অডিও track পাওয়া যায়নি", "No separate audio track found in this video");
        EN.put("এই ভিডিওতে একটাই অডিও track আছে:", "This video has only one audio track: ");
        EN.put("এক গান শেষ হওয়ার আগেই পরের গান আস্তে আস্তে মিশে শুরু হবে।", "The next song fades in before the current one ends. ");
        EN.put("এক ফ্রেম পেছনে", "One frame back");
        EN.put("এক ফ্রেম সামনে", "One frame forward");
        EN.put("একই Wi-Fi-র DLNA/UPnP ও network share খোঁজা হচ্ছে…", "Searching DLNA/UPnP and network shares on this Wi-Fi…");
        EN.put("একটাই অডিও track আছে:", "Only one audio track: ");
        EN.put("এখনকার PIN", "Current PIN");
        EN.put("এখনকার PIN ভুল", "Current PIN is wrong");
        EN.put("এখনকার জায়গা A করুন (", "Set A at current position (");
        EN.put("এখনকার জায়গা B করুন (", "Set B at current position (");
        EN.put("এখনকার জায়গায় bookmark (", "Bookmark at current position (");
        EN.put("এখনো কিছু চালানো হয়নি।", "Nothing played yet.");
        EN.put("এখনো কিছু সেভ করা নেই।", "Nothing saved yet.");
        EN.put("এখনো পছন্দের কিছু নেই। আইটেমে লম্বা চাপ দিয়ে পছন্দে যোগ করুন।", "No favorites yet. Long-press an item to add it to Favorites.");
        EN.put("এবার ফাইলের ভেতরের আসল tag-ই বদলাবে", "Now the real tags inside the file will change ");
        EN.put("এর আগের কিছু নেই", "Nothing before this");
        EN.put("এর পরেই চলবে", "Will play next");
        EN.put("এর পরেই চালাও (Play Next)", "Play Next");
        EN.put("এর পরের কিছু নেই", "Nothing after this");
        EN.put("ওপর-নিচ swipe-এ brightness / volume", "Vertical swipe for brightness / volume");
        EN.put("ওপরে", "Top");
        EN.put("কম (ধীরে বদলাবে)", "Low (changes slowly)");
        EN.put("কমলা", "Orange");
        EN.put("কিছু পাওয়া যায়নি এখনো। TV/NAS/PC একই Wi-Fi-তে চালু", "Nothing found yet. Make sure the TV/NAS/PC is on and on the same Wi-Fi, ");
        EN.put("কোন bookmark মুছবেন?", "Which bookmark to delete?");
        EN.put("কোন playlist-এ যোগ করবেন?", "Add to which playlist?");
        EN.put("কোনো TV/Cast device পাওয়া যায়নি — একই Wi-Fi-তে TV চালু আছে কিনা দেখুন", "No TV/Cast device found — check the TV is on and on the same Wi-Fi");
        EN.put("কোনো crash log নেই — ভালো খবর", "No crash log — good news");
        EN.put("কোনো playlist নেই। নিচের বোতামে নতুন playlist বানান, অথবা আইটেমে লম্বা চাপ দিন।", "No playlists yet. Create one with the button below, or long-press an item.");
        EN.put("কোনো জোর করে বিজ্ঞাপন নেই • Offline friendly • বাংলা UI", "No forced ads • Offline friendly • English / Bangla UI");
        EN.put("কোনো ঠিকানা দেওয়া হয়নি।", "No address given.");
        EN.put("কোনো ধারা (genre) পাওয়া যায়নি। গানের ফাইলে genre তথ্য থাকলে এখানে দেখাবে।", "No genres found. If song files have genre info, it will show here.");
        EN.put("কোনো ফোল্ডার লুকানো নেই। আইটেমে লম্বা চাপ দিয়ে ফোল্ডার লুকানো যায়।", "No hidden folders. Long-press an item to hide its folder.");
        EN.put("কোনোটা নয়", "None");
        EN.put("খুব বেশি", "Very high");
        EN.put("খুলুন", "Open");
        EN.put("খোঁজা শুরু করা গেল না:", "Could not start search: ");
        EN.put("খোঁজা হচ্ছে… কিছুক্ষণ অপেক্ষা করুন, পাওয়া গেলে list-এ আসবে।", "Searching… wait a moment, results will appear in the list.");
        EN.put("গান", "Music");
        EN.put("গান / ব্যাকগ্রাউন্ড অডিও নিয়ন্ত্রণ", "Music / background audio controls");
        EN.put("গান আগের মতোই equalizer/lyricsসহ চলবে।", "Music keeps playing with equalizer/lyrics as before.");
        EN.put("গান চালাতে tap করুন", "Tap to play music");
        EN.put("গান চালু হলো", "Music playing");
        EN.put("গান ব্যাকগ্রাউন্ডে চলবে — app বন্ধ করলেও, screen off থাকলেও।\nNotification / lock screen থেকে নিয়ন্ত্রণ করা যাবে।", "Music plays in background — even if the app is closed or screen is off.\nControl it from notification / lock screen.");
        EN.put("গান — Crossfade", "Music — Crossfade");
        EN.put("গানের tag পড়া হচ্ছে…", "Reading song tags…");
        EN.put("গানের tag বদলান", "Edit song tags");
        EN.put("ঘোরা শুরু করা গেল না:", "Could not start browsing: ");
        EN.put("চলমান গান সরানো যাবে না", "Cannot remove the playing song");
        EN.put("চাপ দিয়ে চালান", "Tap to play");
        EN.put("চালাও", "Play");
        EN.put("চালান", "Play");
        EN.put("চালানো গেল না", "Could not play");
        EN.put("চালানো গেল না:", "Could not play: ");
        EN.put("চালানো শুরু করা গেল না:", "Could not start playback: ");
        EN.put("চালানোর history Export করুন (JSON share)", "Export playback history (JSON share)");
        EN.put("চালানোর history মুছুন", "Clear playback history");
        EN.put("চালানোর মতো কিছু পাওয়া যায়নি", "Nothing to play");
        EN.put("চালিয়ে যান", "Continue");
        EN.put("জন শিল্পী", " artists");
        EN.put("টি অ্যালবাম", " albums");
        EN.put("টি আইটেম", " items");
        EN.put("টি আইটেম (FTP)", " items (FTP)");
        EN.put("টি গান", " songs");
        EN.put("টি পাওয়া গেছে…", " found…");
        EN.put("টি প্লেলিস্ট", " playlists");
        EN.put("টি ভিডিও", " videos");
        EN.put("টি, Subtitle track:", ", subtitle tracks: ");
        EN.put("টি\n", "\n");
        EN.put("টিক তুলে দিলে section লুকিয়ে যাবে।", "Untick to hide a section.");
        EN.put("ঠিক আছে", "OK");
        EN.put("ঠিক করে চাপুন।", "fix it and tap Refresh.");
        EN.put("ডিফল্ট Subtitle ভাষা:", "Default subtitle language: ");
        EN.put("ডিফল্ট speed:", "Default speed: ");
        EN.put("ডিফল্ট অডিও ভাষা:", "Default audio language: ");
        EN.put("তথ্য", "Info");
        EN.put("তথ্য (Info)", "Info");
        EN.put("তথ্য পড়া হচ্ছে…", "Reading info…");
        EN.put("তথ্য বদল হলো", "Info updated");
        EN.put("তথ্য বদলানো গেল না (এই ফাইলে অনুমতি নেই)", "Could not edit info (no permission for this file)");
        EN.put("তথ্য বদলানো গেল না:", "Could not edit info: ");
        EN.put("থামাও", "Pause");
        EN.put("থেকে", "from");
        EN.put("দুইবার দেওয়া PIN মিলল না", "The two PINs do not match");
        EN.put("ধারা (Genre)", "Genre");
        EN.put("নতুন PIN (কমপক্ষে 4 সংখ্যা)", "New PIN (at least 4 digits)");
        EN.put("নতুন PIN আবার দিন", "Enter new PIN again");
        EN.put("নতুন Playlist", "New Playlist");
        EN.put("নতুন যোগ", "Recently Added");
        EN.put("নাম (AZ)", "Name (A-Z)");
        EN.put("নাম (Title)", "Title");
        EN.put("নাম (ZA)", "Name (Z-A)");
        EN.put("নাম খালি রাখা যাবে না", "Name cannot be empty");
        EN.put("নাম দিন, যেমন: বাড়ির PC / NAS", "Give a name, e.g. Home PC / NAS");
        EN.put("নাম বদলান", "Rename");
        EN.put("নাম/তথ্য বদলান", "Edit name / info");
        EN.put("নাম/তথ্য বদলান (Metadata)", "Edit name / info (Metadata)");
        EN.put("নাম:", "Name: ");
        EN.put("নিচে", "Bottom");
        EN.put("নিচের section গুলো দিয়ে ওপরে-নিচে সাজান;", "Use Up/Down to reorder the sections below; ");
        EN.put("নিজে .lrc ফাইল বেছে দিতে পারেন।", "You can choose a .lrc file yourself.");
        EN.put("নীল", "Blue");
        EN.put("পছন্দ", "Favorites");
        EN.put("পছন্দ থেকে সরান", "Remove from Favorites");
        EN.put("পছন্দ থেকে সরানো হলো", "Removed from Favorites");
        EN.put("পছন্দে যোগ করুন", "Add to Favorites");
        EN.put("পছন্দে যোগ হলো", "Added to Favorites");
        EN.put("পরের", "Next");
        EN.put("পুরোনো আগে", "Oldest first");
        EN.put("পেছনে যান", "Go back");
        EN.put("প্লেলিস্ট", "Playlists");
        EN.put("ফাইল খালি বা পড়া যায়নি", "File is empty or unreadable");
        EN.put("ফাইল পড়া গেল না", "Could not read file");
        EN.put("ফাইল বাছার app পাওয়া যায়নি", "No file picker app found");
        EN.put("ফাইল বেছে চালানো যাবে। যেমন: smb://192.168.0.10/Movies/", "then pick a file to play. E.g. smb://192.168.0.10/Movies/ ");
        EN.put("ফাইলে লেখা গেল না", "Could not write file");
        EN.put("ফোল্ডার আবার দেখা যাবে:", "Folder will be shown again: ");
        EN.put("ফোল্ডার ঘুরে দেখুন", "Browse folder");
        EN.put("ফোল্ডার ঘুরে দেখুন (SMB/FTP)", "Browse folder (SMB/FTP)");
        EN.put("ফোল্ডার ঘোরা শুধু SMB/FTP ঠিকানায় হবে — সরাসরি link হলে চালাও চাপুন", "Folder browsing works for SMB/FTP addresses — for a direct link tap Play");
        EN.put("ফোল্ডার পড়া হচ্ছে… (server চালু ও একই Wi-Fi-তে থাকতে হবে)", "Reading folder… (server must be on and on same Wi-Fi)");
        EN.put("ফোল্ডার লুকানো হলো। Settings থেকে আবার দেখানো যাবে।", "Folder hidden. You can show it again from Settings.");
        EN.put("ফোল্ডার — চাপ দিয়ে ঢুকুন", "Folder — tap to open");
        EN.put("ফোল্ডার:", "Folder: ");
        EN.put("ফ্রেম", "Frame");
        EN.put("ফ্রেম ধরে ধরে (pause অবস্থায়)", "Frame by frame (while paused)");
        EN.put("ফ্রেম পেছনে • ফ্রেম সামনে", "Frame back • Frame forward");
        EN.put("বন্ধ", "Off");
        EN.put("বন্ধ (gapless চলবে)", "Off (gapless)");
        EN.put("বা ftp://user:password@192.168.0.10/", "or ftp://user:password@192.168.0.10/");
        EN.put("বাংলা", "Bangla");
        EN.put("বাংলা (bn)", "Bangla (bn)");
        EN.put("বাইরের subtitle চালু (", "External subtitles on (");
        EN.put("বানান", "Create");
        EN.put("বেগুনি", "Purple");
        EN.put("বেশি", "High");
        EN.put("বেশি চলা", "Most Played");
        EN.put("ব্যবস্থা ইত্যাদি) পূরণ করতে হবে। নিজের ফোনে ব্যবহারে কোনো সমস্যা নেই।", "arrangements etc.). No problem for personal use on your own phone.");
        EN.put("ব্যাকগ্রাউন্ড", "Background");
        EN.put("ব্যাকগ্রাউন্ড অডিও চলছে", "Background audio playing");
        EN.put("ব্যাকগ্রাউন্ড অডিও চালু — Home চাপলে বা screen off হলেও শব্দ চলবে", "Background audio on — sound continues on Home or screen off");
        EN.put("ব্যাকগ্রাউন্ড অডিও চালু — Home চাপলেও শব্দ চলবে,", "Background audio on — sound continues on Home, ");
        EN.put("ব্যাকগ্রাউন্ড অডিও বন্ধ", "Background audio off");
        EN.put("ব্যাকগ্রাউন্ডে চলা ভিডিওর অডিও নিয়ন্ত্রণ", "Controls for video audio playing in background");
        EN.put("ভিডিও", "Video");
        EN.put("ভিডিও engine:", "Video engine: ");
        EN.put("ভিডিওর তথ্য", "Video info");
        EN.put("ভুল PIN — আবার চেষ্টা করুন", "Wrong PIN — try again");
        EN.put("মিনিট পর গান থামবে", " min, music will stop");
        EN.put("মিনিট পর থামবে", " min, will stop");
        EN.put("মুছুন", "Delete");
        EN.put("মুছে যাবে। গান/ভিডিও ফাইল মুছবে না।", "will be deleted. Song/video files will not be deleted.");
        EN.put("যেখানে থামিয়েছিলেন সেখান থেকে চালু (Auto-Resume)", "Resume where you stopped (Auto-Resume)");
        EN.put("যেখানে থামিয়েছিলেন সেখান থেকে চালু হলো (", "Resumed where you stopped (");
        EN.put("যোগ হলো:", "Added: ");
        EN.put("রঙ বদলান", "Change color");
        EN.put("লম্বা চাপ ধরে রাখলে speed:", "Hold long-press speed: ");
        EN.put("লাইন)", " lines)");
        EN.put("লাল", "Red");
        EN.put("লুকানো ফোল্ডার", "Hidden folders");
        EN.put("লোড হচ্ছে…", "Loading…");
        EN.put("শিল্পী", "Artists");
        EN.put("শিল্পী (Artist)", "Artist");
        EN.put("শিল্পী:", "Artist: ");
        EN.put("শুধু ফোনের media তথ্য (নাম/শিল্পী) বদলাবে, ফাইলের ভেতরের tag নয়।", "Only the phone media info (name/artist) will change, not tags inside the file. ");
        EN.put("শেষবার যেখানে ছিলেন", "Last used tab");
        EN.put("সঠিক link নয় — http://, https://, smb://, ftp:// বা rtsp:// দিয়ে শুরু হতে হবে", "Not a valid link — must start with http://, https://, smb://, ftp:// or rtsp://");
        EN.put("সব গান", "All songs");
        EN.put("সবসময় Landscape", "Always Landscape");
        EN.put("সবসময় Portrait", "Always Portrait");
        EN.put("সবুজ", "Green");
        EN.put("সময় লম্বা আগে", "Longest first");
        EN.put("সময়:", "Duration: ");
        EN.put("সরাসরি video / গান / live stream-এর link দিন (MP4, MKV, MP3, HLS .m3u8)।\n", "Give a direct video / song / live stream link (MP4, MKV, MP3, HLS .m3u8).\n");
        EN.put("সরাসরি চালান", "Play directly");
        EN.put("সাদা", "White");
        EN.put("সাম্প্রতিক", "Recent");
        EN.put("সাম্প্রতিক আগে", "Recent first");
        EN.put("সাল (Year)", "Year");
        EN.put("সেকেন্ড", "seconds");
        EN.put("সেভ করা network location (চাপ দিলে চলবে, লম্বা চাপে মুছবে)", "Saved network locations (tap to play, long-press to delete)");
        EN.put("সেভ করুন", "Save");
        EN.put("সেভ হলো", "Saved");
        EN.put("স্বাভাবিক", "Normal");
        EN.put("স্বাভাবিক (1x)", "Normal (1x)");
        EN.put("হলুদ", "Yellow");
        EN.put("— আবার দেখান", "— Show again");
        EN.put("— এবার B বসান", "— now set B");
        EN.put("— কোনো crash log নেই।", "— no crash log.");
        EN.put("• Built-in engine: Media3 ExoPlayer — ফোনের hardware", "• Built-in engine: Media3 ExoPlayer — phone hardware ");
        EN.put("decoder দিয়ে 4K পর্যন্ত মসৃণ; এটাই ডিফল্ট, Auto mode-এ", "decoder, smooth up to 4K; this is the default, in Auto mode ");
        EN.put("সমস্যা হলে নিজে Power engine-এ যাবে।", "a problem switches to the Power engine by itself.");
        EN.put("• Crash log শুধু এই ফোনেই থাকে — Settings থেকে আপনি নিজে", "• Crash log stays only on this phone — from Settings you yourself ");
        EN.put("• JAudioTagger (গানের tag editing) — GNU Lesser General", "• JAudioTagger (song tag editing) — GNU Lesser General ");
        EN.put("• Network location-এর link-এ password থাকলে সেটা app-এর", "• If a network location link contains a password, it stays in the app ");
        EN.put("• SMB/FTP-তে user/password ভুল, বা server বন্ধ\n", "• Wrong SMB/FTP user/password, or server is off\n");
        EN.put("• VM Player-এর নিজের code এই app-এর অংশ।\n\n", "• VM Player own code is part of this app.\n\n");
        EN.put("• server/PC চালু আছে তো? একই Wi-Fi-তে আছে তো?\n", "• Is the server/PC on? On the same Wi-Fi?\n");
        EN.put("• user/password ঠিক আছে তো? (smb://user:password@host/Share/)\n", "• Are user/password correct? (smb://user:password@host/Share/)\n");
        EN.put("• অনলাইন link ভুল, মেয়াদ শেষ, বা সরাসরি media link নয়\n", "• Online link is wrong, expired, or not a direct media link\n");
        EN.put("• ইন্টারনেট সংযোগ নেই", "• No internet connection");
        EN.put("• ইন্টারনেট সংযোগ নেই\n\n", "• No internet connection\n\n");
        EN.put("• কোনো account লাগে না, কোনো তথ্য কোথাও পাঠানো হয় না।\n", "• No account needed, no data is sent anywhere.\n");
        EN.put("• আপডেট চেক শুধু GitHub-এ নতুন সংস্করণ আছে কিনা দেখে; ", "• The update check only asks GitHub whether a newer version exists; ");
        EN.put("Settings থেকে বন্ধ করা যায়।\n", "it can be turned off in Settings.\n");
        EN.put("• গান: নিজস্ব foreground service — equalizer, lyrics,", "• Music: own foreground service — equalizer, lyrics, ");
        EN.put("• ফাইল নষ্ট বা অসম্পূর্ণ download\n", "• File is damaged or incomplete download\n");
        EN.put("• ফোল্ডার share করা আছে তো?\n", "• Is the folder shared?\n");
        EN.put("• ভিডিওর codec (যেমন কিছু MKV / AC3-DTS অডিও) ফোনে সমর্থিত নয়\n", "• Video codec (e.g. some MKV / AC3-DTS audio) unsupported on phone\n");
        EN.put("• লম্বা চাপে আরো option", "• Long-press for more options");
        EN.put("তথ্য পাওয়া গেল না", "Information not available");
        SPECIAL_BN.put("A-B Repeat (loop a section)", "A-B রিপিট (একই অংশ বারবার)");
        SPECIAL_BN.put("A-B Repeat", "A-B রিপিট");
        SPECIAL_BN.put("All-in-one Video + Music + Online Stream Player", "সব একসাথে ভিডিও + গান + অনলাইন স্ট্রিম প্লেয়ার");
        SPECIAL_BN.put("App Lock (PIN)", "অ্যাপ লক (PIN)");
        SPECIAL_BN.put("Aspect ratio", "ছবির অনুপাত");
        SPECIAL_BN.put("Audio output (Power engine)", "অডিও আউটপুট (Power engine)");
        SPECIAL_BN.put("Bass Boost", "বেস বুস্ট");
        SPECIAL_BN.put("Built-in player", "Built-in প্লেয়ার");
        SPECIAL_BN.put("Crossfade", "ক্রসফেড");
        SPECIAL_BN.put("Decoder", "ডিকোডার");
        SPECIAL_BN.put("Delay", "দেরি");
        SPECIAL_BN.put("Engine: Power (libVLC", "ইঞ্জিন: Power (libVLC");
        SPECIAL_BN.put("Equalizer", "ইকুয়ালাইজার");
        SPECIAL_BN.put("License notice", "লাইসেন্স নোটিশ");
        SPECIAL_BN.put("Lyrics", "গানের কথা");
        SPECIAL_BN.put("More options", "আরো অপশন");
        SPECIAL_BN.put("Pitch", "পিচ");
        SPECIAL_BN.put("Playback", "চালানো");
        SPECIAL_BN.put("Player Engine", "প্লেয়ার ইঞ্জিন");
        SPECIAL_BN.put("Playlist", "প্লেলিস্ট");
        SPECIAL_BN.put("Preset", "প্রিসেট");
        SPECIAL_BN.put("Privacy", "গোপনীয়তা");
        SPECIAL_BN.put("Queue", "কিউ");
        SPECIAL_BN.put("Repeat one", "একটাই আবার চলবে");
        SPECIAL_BN.put("Repeat", "রিপিট");
        SPECIAL_BN.put("Screen orientation", "স্ক্রিনের দিক");
        SPECIAL_BN.put("Shuffle", "শাফল");
        SPECIAL_BN.put("Sleep Timer", "স্লিপ টাইমার");
        SPECIAL_BN.put("Sleep timer", "স্লিপ টাইমার");
        SPECIAL_BN.put("Speed", "গতি");
        SPECIAL_BN.put("Storage", "স্টোরেজ");
        SPECIAL_BN.put("Subtitle delay", "সাবটাইটেল দেরি");
        SPECIAL_BN.put("Subtitle size", "সাবটাইটেলের আকার");
        SPECIAL_BN.put("Subtitle style", "সাবটাইটেলের ধরন");
        SPECIAL_BN.put("Subtitle", "সাবটাইটেল");
        SPECIAL_BN.put("Swipe sensitivity", "সোয়াইপের সংবেদনশীলতা");
        SPECIAL_BN.put("Theme / Color", "থিম / রঙ");
        SPECIAL_BN.put("Virtualizer", "ভার্চুয়ালাইজার");
        SPECIAL_BN.put("Appearance", "চেহারা");
        SPECIAL_BN.put("Library", "লাইব্রেরি");
        SPECIAL_BN.put("About", "সম্পর্কে");
        SPECIAL_BN.put("Gestures", "ইশারা");
        SPECIAL_BN.put("Backup and Restore", "ব্যাকআপ ও পুনরুদ্ধার");
        SPECIAL_BN.put("History and Cache", "ইতিহাস ও ক্যাশ");
        SPECIAL_BN.put("Hidden folders", "লুকানো ফোল্ডার");
        SPECIAL_BN.put("Customize Home", "হোম সাজানো");
        SPECIAL_BN.put("Speed: %.2fx", "গতি: %.2fx");
        SPECIAL_BN.put("Pitch: %.2fx", "পিচ: %.2fx");
        SPECIAL_BN.put("Preset: ", "প্রিসেট: ");
        SPECIAL_BN.put("Subtitle delay: ", "সাবটাইটেল দেরি: ");
        SPECIAL_BN.put("Subtitle size: ", "সাবটাইটেলের আকার: ");
        SPECIAL_BN.put("Delay: ", "দেরি: ");
        SPECIAL_BN.put("Theme", "থিম");
        SPECIAL_BN.put("Accent color", "রঙের ছোঁয়া");
        SPECIAL_BN.put("Dark", "গাঢ়");
        SPECIAL_BN.put("Light", "হালকা");
        SPECIAL_BN.put("Video engine", "ভিডিও ইঞ্জিন");
        SPECIAL_BN.put("4K performance mode", "4K পারফরম্যান্স মোড");
        SPECIAL_BN.put("Tunneling (4K, experimental)", "টানেলিং (4K, পরীক্ষামূলক)");
        SPECIAL_BN.put("Smoother 4K on some phones; keep off if problems appear", "কিছু ফোনে 4K আরও মসৃণ হয়; সমস্যা হলে বন্ধ রাখুন");
        SPECIAL_BN.put("Audio output", "অডিও আউটপুট");
        SPECIAL_BN.put("Default speed", "ডিফল্ট গতি");
        SPECIAL_BN.put("Resume where you stopped", "যেখানে থামিয়েছিলেন সেখান থেকে চালু");
        SPECIAL_BN.put("Screen orientation", "স্ক্রিনের দিক");
        SPECIAL_BN.put("Default audio language", "ডিফল্ট অডিও ভাষা");
        SPECIAL_BN.put("Default subtitle language", "ডিফল্ট সাবটাইটেল ভাষা");
        SPECIAL_BN.put("Subtitle text size", "সাবটাইটেলের লেখার আকার");
        SPECIAL_BN.put("Subtitle color", "সাবটাইটেলের রঙ");
        SPECIAL_BN.put("Subtitle position", "সাবটাইটেলের অবস্থান");
        SPECIAL_BN.put("Double-tap seek", "দুইবার চাপে এগোনো/পেছানো");
        SPECIAL_BN.put("Swipe sensitivity", "সোয়াইপের সংবেদনশীলতা");
        SPECIAL_BN.put("Long-press speed boost", "লম্বা চাপে গতি বাড়ানো");
        SPECIAL_BN.put("Horizontal swipe to seek", "আড়াআড়ি সোয়াইপে এগোনো/পেছানো");
        SPECIAL_BN.put("Vertical swipe for brightness and volume", "ওপর-নিচ সোয়াইপে উজ্জ্বলতা ও শব্দ");
        SPECIAL_BN.put("Open app on", "অ্যাপ খুললে প্রথমে");
        SPECIAL_BN.put("Hidden folders", "লুকানো ফোল্ডার");
        SPECIAL_BN.put("Clear playback history", "চালানোর ইতিহাস মুছুন");
        SPECIAL_BN.put("Clear cache", "ক্যাশ পরিষ্কার করুন");
        SPECIAL_BN.put("Export playback history", "চালানোর ইতিহাস পাঠান");
        SPECIAL_BN.put("Storage used", "ব্যবহৃত জায়গা");
        SPECIAL_BN.put("App Lock", "অ্যাপ লক");
        SPECIAL_BN.put("Change PIN", "PIN বদলান");
        SPECIAL_BN.put("Turn off App Lock", "অ্যাপ লক বন্ধ করুন");
        SPECIAL_BN.put("Turn on App Lock with a PIN", "PIN দিয়ে অ্যাপ লক চালু করুন");
        SPECIAL_BN.put("Back up settings", "সেটিংস ব্যাকআপ নিন");
        SPECIAL_BN.put("Restore from backup", "ব্যাকআপ থেকে ফিরিয়ে আনুন");
        SPECIAL_BN.put("About VM Player", "VM Player সম্পর্কে");
        SPECIAL_BN.put("View crash log", "ক্র্যাশ লগ দেখুন");
        SPECIAL_BN.put("Send crash log", "ক্র্যাশ লগ পাঠান");
        SPECIAL_BN.put("Delete crash log", "ক্র্যাশ লগ মুছুন");
        SPECIAL_BN.put("No crash log", "কোনো ক্র্যাশ লগ নেই");
        SPECIAL_BN.put("No hidden folders", "কোনো ফোল্ডার লুকানো নেই");
        SPECIAL_BN.put("Show again", "আবার দেখান");
        SPECIAL_BN.put("Music", "গান");
        SPECIAL_BN.put("Subtitles", "সাবটাইটেল");
        SPECIAL_BN.put("Built-in is the default player. In Auto, a problem switches to the Power engine (VLC) by itself. Music keeps equalizer and lyrics.", "Built-in-ই ডিফল্ট প্লেয়ার। Auto-তে সমস্যা হলে নিজে নিজে Power ইঞ্জিনে (VLC) যাবে। গানে equalizer ও lyrics আগের মতোই থাকবে।");
        SPECIAL_BN.put("Songs blend into the next song. Off means gapless playback.", "এক গান পরের গানে মিশে যাবে। বন্ধ থাকলে ফাঁক ছাড়া চলবে।");
        SPECIAL_BN.put("Orange", "কমলা");
        SPECIAL_BN.put("Green", "সবুজ");
        SPECIAL_BN.put("Blue", "নীল");
        SPECIAL_BN.put("Purple", "বেগুনি");
        SPECIAL_BN.put("Red", "লাল");
        SPECIAL_BN.put("White", "সাদা");
        SPECIAL_BN.put("Yellow", "হলুদ");
        SPECIAL_BN.put("Cyan", "আকাশি");
        SPECIAL_BN.put("Bottom", "নিচে");
        SPECIAL_BN.put("Top", "ওপরে");
        SPECIAL_BN.put("None", "কোনোটা নয়");
        SPECIAL_BN.put("Off", "বন্ধ");
        SPECIAL_BN.put("seconds", "সেকেন্ড");
        SPECIAL_BN.put("Low", "কম");
        SPECIAL_BN.put("Normal", "স্বাভাবিক");
        SPECIAL_BN.put("High", "বেশি");
        SPECIAL_BN.put("Very high", "খুব বেশি");
        SPECIAL_BN.put("Always Landscape", "সবসময় আড়াআড়ি");
        SPECIAL_BN.put("Always Portrait", "সবসময় খাড়া");
        SPECIAL_BN.put("Rotate with phone", "ফোন ঘোরালে ঘুরবে");
        SPECIAL_BN.put("Auto (match video)", "স্বয়ংক্রিয় (ভিডিও অনুযায়ী)");
        SPECIAL_BN.put("Last used tab", "শেষবারের tab");
        SPECIAL_BN.put("Video", "ভিডিও");
        SPECIAL_BN.put("Online", "অনলাইন");
        SPECIAL_BN.put("remaining", "বাকি");
        SPECIAL_BN.put("Frame back", "ফ্রেম পেছনে");
        SPECIAL_BN.put("Frame forward", "ফ্রেম সামনে");
        SPECIAL_BN.put("Cache", "ক্যাশ");
        SPECIAL_BN.put("app", "অ্যাপ");
        SPECIAL_BN.put("App", "অ্যাপ");
        SPECIAL_BN.put("tab", "ট্যাব");
        SPECIAL_BN.put("playlist", "প্লেলিস্ট");
        SPECIAL_BN.put("bookmark", "বুকমার্ক");
        SPECIAL_BN.put("tag", "ট্যাগ");
        SPECIAL_BN.put("Tag", "ট্যাগ");
        SPECIAL_BN.put("Screenshot", "স্ক্রিনশট");
        SPECIAL_BN.put("Share", "শেয়ার");
        SPECIAL_BN.put("Size", "আকার");
        SPECIAL_BN.put("Track", "ট্র্যাক");
        SPECIAL_BN.put("device", "ডিভাইস");
        SPECIAL_BN.put("Network", "নেটওয়ার্ক");
        SPECIAL_BN.put("network", "নেটওয়ার্ক");
        SPECIAL_BN.put("location", "লোকেশন");
        SPECIAL_BN.put("Permission", "অনুমতি");
        SPECIAL_BN.put("mode", "মোড");
        SPECIAL_BN.put("band", "ব্যান্ড");
        SPECIAL_BN.put("dialog", "ডায়ালগ");
        SPECIAL_BN.put("hardware", "হার্ডওয়্যার");
        SPECIAL_BN.put("software", "সফটওয়্যার");
        SPECIAL_BN.put("option", "অপশন");
        SPECIAL_BN.put("private", "প্রাইভেট");
        SPECIAL_BN.put("public", "পাবলিক");
        SPECIAL_BN.put("Store", "স্টোর");
        SPECIAL_BN.put("account", "অ্যাকাউন্ট");
        SPECIAL_BN.put("code", "কোড");
        SPECIAL_BN.put("login", "লগইন");
        SPECIAL_BN.put("host", "হোস্ট");
        SPECIAL_BN.put("version", "ভার্সন");
        SPECIAL_BN.put("native", "নেটিভ");
        SPECIAL_BN.put("library", "লাইব্রেরি");
        SPECIAL_BN.put("notice", "নোটিশ");
        SPECIAL_BN.put("source", "সোর্স");
        SPECIAL_BN.put("license", "লাইসেন্স");
        SPECIAL_BN.put("editing", "এডিটিং");
        SPECIAL_BN.put("foreground", "ফোরগ্রাউন্ড");
        SPECIAL_BN.put("service", "সার্ভিস");
        SPECIAL_BN.put("equalizer", "ইকুয়ালাইজার");
        SPECIAL_BN.put("lyrics", "লিরিক্স");
        SPECIAL_BN.put("live stream", "লাইভ স্ট্রিম");
        SPECIAL_BN.put("video", "ভিডিও");
        SPECIAL_BN.put("backup", "ব্যাকআপ");
        SPECIAL_BN.put("surround", "সারাউন্ড");
        SPECIAL_BN.put("player", "প্লেয়ার");
        SPECIAL_BN.put("Player", "প্লেয়ার");
        SPECIAL_BN.put("engine", "ইঞ্জিন");
        SPECIAL_BN.put("Built-in", "বিল্ট-ইন");
        SPECIAL_BN.put("Offline friendly", "অফলাইন-বান্ধব");
        SPECIAL_BN.put("link", "লিংক");
        SPECIAL_BN.put("track", "ট্র্যাক");
        SPECIAL_BN.put("server", "সার্ভার");
        SPECIAL_BN.put("password", "পাসওয়ার্ড");
        SPECIAL_BN.put("screen", "স্ক্রিন");
        SPECIAL_BN.put("Screen", "স্ক্রিন");
        SPECIAL_BN.put("user", "ইউজার");
        SPECIAL_BN.put("subtitle", "সাবটাইটেল");
        SPECIAL_BN.put("Bookmark", "বুকমার্ক");
        SPECIAL_BN.put("media", "মিডিয়া");
        SPECIAL_BN.put("codec", "কোডেক");
        SPECIAL_BN.put("share", "শেয়ার");
        SPECIAL_BN.put("log", "লগ");
        SPECIAL_BN.put("lock", "লক");
        SPECIAL_BN.put("delay", "দেরি");
        SPECIAL_BN.put("decoding", "ডিকোডিং");
        SPECIAL_BN.put("sync", "সিঙ্ক");
        SPECIAL_BN.put("screenshot", "স্ক্রিনশট");
        SPECIAL_BN.put("permission", "অনুমতি");
        SPECIAL_BN.put("off", "বন্ধ");
        SPECIAL_BN.put("list", "তালিকা");
        SPECIAL_BN.put("genre", "ধরন");
        SPECIAL_BN.put("Genre", "ধরন");
        SPECIAL_BN.put("format", "ফরম্যাট");
        SPECIAL_BN.put("download", "ডাউনলোড");
        SPECIAL_BN.put("battery", "ব্যাটারি");
        SPECIAL_BN.put("Home", "হোম");
        SPECIAL_BN.put("History", "ইতিহাস");
        SPECIAL_BN.put("Auto (full screen)", "অটো (ফুল স্ক্রিন)");
        SPECIAL_BN.put("Fit", "ফিট");
        SPECIAL_BN.put("Fill", "ভরাট");
        SPECIAL_BN.put("Engine", "ইঞ্জিন");
        SPECIAL_BN.put("Crash", "ক্র্যাশ");
        SPECIAL_BN.put("crash", "ক্র্যাশ");
        SPECIAL_BN.put("Backup", "ব্যাকআপ");
        SPECIAL_BN.put("zoom", "জুম");
        SPECIAL_BN.put("Zoom", "জুম");
        SPECIAL_BN.put("tap", "চাপ");
        SPECIAL_BN.put("reset", "রিসেট");
        SPECIAL_BN.put("pinch", "চিমটি");
        SPECIAL_BN.put("pause", "বিরতি");
        SPECIAL_BN.put("notification", "নোটিফিকেশন");
        SPECIAL_BN.put("Notification", "নোটিফিকেশন");
        SPECIAL_BN.put("Year", "বছর");
        SPECIAL_BN.put("Title", "শিরোনাম");
        SPECIAL_BN.put("Stretch", "টানটান");
        SPECIAL_BN.put("Software", "সফটওয়্যার");
        SPECIAL_BN.put("Restore", "ফিরিয়ে আনা");
        SPECIAL_BN.put("Metadata", "মেটাডেটা");
        SPECIAL_BN.put("Hardware", "হার্ডওয়্যার");
        SPECIAL_BN.put("Dual", "দ্বৈত");
        SPECIAL_BN.put("Artist", "শিল্পী");
        SPECIAL_BN.put("Album", "অ্যালবাম");
        SPECIAL_BN.put("Tap a color to apply it", "রঙে চাপ দিলেই বসে যাবে");
        SPECIAL_BN.put("Reds", "লাল রঙসমূহ");
        SPECIAL_BN.put("Oranges", "কমলা রঙসমূহ");
        SPECIAL_BN.put("Yellows", "হলুদ রঙসমূহ");
        SPECIAL_BN.put("Greens", "সবুজ রঙসমূহ");
        SPECIAL_BN.put("Teals", "সবুজাভ নীল রঙসমূহ");
        SPECIAL_BN.put("Blues", "নীল রঙসমূহ");
        SPECIAL_BN.put("Purples", "বেগুনি রঙসমূহ");
        SPECIAL_BN.put("Pinks", "গোলাপি রঙসমূহ");
        SPECIAL_BN.put("Browns", "বাদামি রঙসমূহ");
        SPECIAL_BN.put("Neutrals", "নিরপেক্ষ রঙসমূহ");
        SPECIAL_BN.put("Custom color", "নিজের রঙ");
        SPECIAL_BN.put("Your own color", "নিজের পছন্দের রঙ");
        SPECIAL_BN.put("Apply", "প্রয়োগ করুন");
        SPECIAL_BN.put("Invalid hex color", "ভুল hex রঙ");
        SPECIAL_BN.put("Choose theme", "থিম বেছে নিন");
        SPECIAL_BN.put("Choose language", "ভাষা বেছে নিন");
        SPECIAL_BN.put("Search language", "ভাষা খুঁজুন");
        SPECIAL_BN.put("Midnight", "মধ্যরাত");
        SPECIAL_BN.put("AMOLED Black", "AMOLED কালো");
        SPECIAL_BN.put("Neon Ring", "নিয়ন রিং");
        SPECIAL_BN.put("Ocean", "মহাসাগর");
        SPECIAL_BN.put("Sunset", "সূর্যাস্ত");
        SPECIAL_BN.put("Forest", "বন");
        SPECIAL_BN.put("Royal Purple", "রাজকীয় বেগুনি");
        SPECIAL_BN.put("Crimson", "গাঢ় লাল");
        SPECIAL_BN.put("Golden", "সোনালি");
        SPECIAL_BN.put("Sakura Pink", "সাকুরা গোলাপি");
        SPECIAL_BN.put("Ice Light", "বরফ হালকা");
        SPECIAL_BN.put("Paper Light", "কাগজ হালকা");
        SPECIAL_BN.put("Colors", "রঙসমূহ");
        SPECIAL_BN.put("Hex color", "Hex রঙ");
        SPECIAL_BN.put("Preview", "ঝলক");
        SPECIAL_BN.put("Hue", "রঙের ধরন");
        SPECIAL_BN.put("Saturation", "রঙের গাঢ়তা");

    }

    public static boolean isEn() { return "en".equals(lang); }
    public static boolean isBn() { return "bn".equals(lang); }
    public static boolean isRtl() { return Customize.isRtl(lang); }

    // v3.4: 42 extra languages live in assets/l10n/<code>.txt, one
    // line per canonical English string in assets/l10n/en.txt.
    // Loaded lazily for the selected language only; any missing line
    // falls back to English, never blank.
    private static java.util.List<String> canon;
    private static java.util.Map<String, String> l10n;
    private static String l10nCode;
    private static java.util.List<String[]> l10nTable;

    public static synchronized void init(android.content.Context c) {
        if (isEn() || isBn()) { l10n = null; l10nCode = lang; l10nTable = null; return; }
        if (lang.equals(l10nCode) && l10n != null) return;
        try {
            if (canon == null) canon = readAssetLines(c, "l10n/en.txt");
            java.util.List<String> lines = readAssetLines(c, "l10n/" + lang + ".txt");
            java.util.Map<String, String> map = new HashMap<>();
            int n = Math.min(canon.size(), lines.size());
            for (int i = 0; i < n; i++) {
                String v = lines.get(i);
                if (v != null && !v.trim().isEmpty()) map.put(canon.get(i), v);
            }
            l10n = map;
            l10nCode = lang;
            l10nTable = null;
        } catch (Exception e) {
            l10n = null;
            l10nCode = lang;
            l10nTable = null;
        }
    }

    private static java.util.List<String> readAssetLines(
            android.content.Context c, String path) throws java.io.IOException {
        java.util.List<String> out = new java.util.ArrayList<>();
        java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(c.getAssets().open(path), "UTF-8"));
        String line;
        while ((line = br.readLine()) != null) out.add(unescape(line));
        br.close();
        return out;
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                if (n == 'n') b.append('\n');
                else if (n == 't') b.append('\t');
                else b.append(n);
            } else b.append(ch);
        }
        return b.toString();
    }

    private static String translate(String english) {
        if (english == null || l10n == null) return english;
        String v = l10n.get(english);
        if (v != null) return v;
        String trimmed = english.trim();
        v = l10n.get(trimmed);
        if (v != null) {
            String lead = english.startsWith(" ") ? " " : "";
            String trail = english.endsWith(" ") && !v.endsWith(" ") ? " " : "";
            return lead + v + trail;
        }
        // Mixed concatenation: fragment replacement, longest first.
        if (l10nTable == null) {
            java.util.List<String[]> list = new java.util.ArrayList<>();
            for (java.util.Map.Entry<String, String> e : l10n.entrySet()) {
                String k = e.getKey();
                if (k.trim().length() >= 3 && !k.equals(e.getValue()))
                    list.add(new String[]{k, e.getValue()});
            }
            java.util.Collections.sort(list, (a, b) -> b[0].length() - a[0].length());
            l10nTable = list;
        }
        return replaceAll(english, l10nTable, false);
    }

    public static String t(String key) {
        String[] v = M.get(key);
        if (v == null) return key;
        if (isEn()) return v[1];
        if (isBn()) return v[0];
        return translate(v[1]);
    }

    /** Remove emoji and decorative symbols, collapse leftover spaces. */
    public static String strip(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length();) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if ((cp >= 0x1F000 && cp <= 0x1FAFF) || (cp >= 0x2600 && cp <= 0x27BF)
                    || (cp >= 0x2B00 && cp <= 0x2BFF) || cp == 0xFE0F || cp == 0x2139
                    || cp == 0xFF0B || cp == 0x25A6 || cp == 0x2630 || cp == 0x2605
                    || cp == 0x2606 || cp == 0x266A || cp == 0x25B6 || cp == 0x23F8
                    || cp == 0x23EE || cp == 0x23ED || cp == 0x23EA || cp == 0x23E9
                    || cp == 0x23F1 || cp == 0x23F0 || cp == 0x2191 || cp == 0x2193
                    || cp == 0x21BB || cp == 0x25CF || (cp >= 0x2190 && cp <= 0x21FF)
                    || cp == 0x2022) {
                continue;
            }
            b.appendCodePoint(cp);
        }
        String out = b.toString().replaceAll("[ \t]{2,}", " ");
        // Trim only decorative leading space, keep meaningful trailing space.
        while (out.startsWith(" ") && out.trim().length() > 0
                && !s.startsWith(" ")) out = out.substring(1);
        return out;
    }

    // Sorted longest-first replacement tables, built lazily.
    private static java.util.List<String[]> enTable;
    private static java.util.List<String[]> bnTable;

    private static java.util.List<String[]> table(boolean toEn) {
        if (toEn && enTable != null) return enTable;
        if (!toEn && bnTable != null) return bnTable;
        java.util.List<String[]> list = new java.util.ArrayList<>();
        if (toEn) {
            for (java.util.Map.Entry<String, String> e : EN.entrySet()) {
                String k = strip(e.getKey());
                if (k.length() >= 2) list.add(new String[]{k, strip(e.getValue())});
            }
            for (String[] v : M.values())
                if (v[0].length() >= 2 && !v[0].equals(v[1])) list.add(new String[]{v[0], v[1]});
        } else {
            for (java.util.Map.Entry<String, String> e : SPECIAL_BN.entrySet())
                list.add(new String[]{e.getKey(), e.getValue()});
            for (java.util.Map.Entry<String, String> e : EN.entrySet()) {
                String en = e.getValue() == null ? "" : e.getValue().trim();
                // Reverse only clean English phrases (word-boundary matched).
                if (en.length() >= 4 && en.matches("[A-Za-z][A-Za-z0-9 /\\-]*")
                        && !e.getKey().contains(en))
                    list.add(new String[]{en, e.getKey().trim()});
            }
            for (String[] v : M.values())
                if (v[1].length() >= 3 && !v[0].equals(v[1]))
                    list.add(new String[]{v[1], v[0]});
        }
        java.util.Collections.sort(list, (a, b) -> b[0].length() - a[0].length());
        // Deduplicate sources, keep first (longest / SPECIAL first for BN).
        java.util.List<String[]> out = new java.util.ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (String[] pair : list) if (seen.add(pair[0])) out.add(pair);
        if (toEn) enTable = out; else bnTable = out;
        return out;
    }

    private static String replaceAll(String s, java.util.List<String[]> table,
                                     boolean wordBoundary) {
        String out = s;
        for (String[] pair : table) {
            String from = pair[0];
            if (from.isEmpty() || !out.contains(from)) continue;
            if (wordBoundary) {
                out = out.replaceAll("(?<![A-Za-z])" + java.util.regex.Pattern.quote(from)
                        + "(?![A-Za-z])",
                        java.util.regex.Matcher.quoteReplacement(pair[1]));
            } else if (from.length() <= 4 && from.matches(".*[\\u0980-\\u09FF].*")) {
                // Short Bangla word: only replace as a whole word, never
                // inside another Bangla word (e.g. lock inside light).
                out = out.replaceAll("(?<![\\u0980-\\u09FF])"
                        + java.util.regex.Pattern.quote(from)
                        + "(?![\\u0980-\\u09FF])",
                        java.util.regex.Matcher.quoteReplacement(pair[1]));
            } else {
                out = out.replace(from, pair[1]);
            }
        }
        return out;
    }

    /**
     * Translate a UI string to the current language. Handles exact
     * literals, trailing/leading-space variants, and mixed
     * concatenations (fragment replacement, longest first), so
     * English mode never shows Bangla and Bangla mode never shows
     * untranslated English UI phrases.
     */
    public static String tr(String s) {
        if (s == null) return "";
        String stripped = strip(s);
        if (isEn()) {
            String v = EN.get(s);
            if (v != null) return v;
            v = EN.get(stripped);
            if (v != null) return v;
            v = EN.get(stripped.trim());
            if (v != null) {
                // Preserve meaningful leading/trailing space of original.
                String lead = stripped.startsWith(" ") ? " " : "";
                String trail = stripped.endsWith(" ") && !v.endsWith(" ") ? " " : "";
                return lead + v + trail;
            }
            return replaceAll(stripped, table(true), false);
        }
        if (isBn()) {
            // Bangla mode: translate known English UI phrases.
            return replaceAll(stripped, table(false), true);
        }
        // Other languages: canonicalize to English first (same path
        // as English mode), then translate from the asset table.
        String english;
        String v = EN.get(s);
        if (v == null) v = EN.get(stripped);
        if (v == null) v = EN.get(stripped.trim());
        if (v != null) {
            String lead = stripped.startsWith(" ") ? " " : "";
            String trail = stripped.endsWith(" ") && !v.endsWith(" ") ? " " : "";
            english = lead + v + trail;
        } else {
            english = replaceAll(stripped, table(true), false);
        }
        return translate(english);
    }
}
