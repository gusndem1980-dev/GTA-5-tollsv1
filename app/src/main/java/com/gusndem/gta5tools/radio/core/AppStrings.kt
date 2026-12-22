package com.gusndem.gta5tools.radio.core

/**
 * Bilingual UI strings (Indonesian default / English) faithfully ported from i18n.js
 * and extended for the MP3->AWC converter, RPF Inspector, Stations, and Settings screens.
 */
enum class AppLang(val code: String, val label: String) {
    ID("id", "Bahasa Indonesia"),
    EN("en", "English")
}

object AppStrings {
    @Volatile
    var currentLang: AppLang = AppLang.ID

    private fun s(id: String, en: String): String = if (currentLang == AppLang.EN) en else id

    fun appSubtitle(): String = s(
        "Ganti lagu stasiun radio GTA V dengan lagumu sendiri. 15 stasiun didukung — diproses lokal di HP ini.",
        "Replace GTA V radio station songs with your own tracks. 15 stations supported — processed locally on this phone."
    )

    // Nav tabs
    fun tabStudio(): String = s("Studio", "Studio")
    fun tabTools(): String = s("Alat AWC", "AWC Tools")
    fun tabStations(): String = s("Stasiun", "Stations")
    fun tabSettings(): String = s("Setelan", "Settings")

    // Steps
    fun step1Title(): String = s("File Stasiun Asli", "Original Station File")
    fun step1Desc(): String = s(
        "Pilih file .rpf dari folder sfx game kamu (misalnya RADIO_02_POP.rpf). Perubahan akan langsung disimpan ke file asli tanpa perlu copy manual.",
        "Choose an .rpf file from your game sfx folder (e.g. RADIO_02_POP.rpf). Changes are written directly to the original file without manual copying."
    )
    fun btnStation(): String = s("Pilih File .RPF", "Choose .RPF File")
    fun btnChangeStation(): String = s("Ganti File", "Change File")

    fun step2Title(): String = s("Daftar Lagu Kamu", "Your Song Playlist")
    fun step2Desc(): String = s(
        "Tambahkan MP3, M4A, OGG, FLAC, atau WAV. Hanya sejumlah lagu yang kamu tambah yang akan diganti — sisanya tetap musik original.",
        "Add MP3, M4A, OGG, FLAC, or WAV files. Only the songs you add will be replaced — remaining slots stay original."
    )
    fun btnSongs(): String = s("Tambah Lagu", "Add Songs")
    fun emptySongsHint(): String = s(
        "Belum ada lagu dipilih. Ketuk tombol di atas untuk menambah file audio.",
        "No songs added yet. Tap the button above to add audio files."
    )
    fun songCount(n: Int, max: Int): String = s(
        "$n dari maks $max lagu",
        "$n of max $max songs"
    )
    fun partialReplaceHint(n: Int, total: Int): String = s(
        "$n slot akan diganti • ${(total - n).coerceAtLeast(0)} slot tetap musik original.",
        "$n slot(s) will be replaced • ${(total - n).coerceAtLeast(0)} slot(s) stay original."
    )
    fun pickSlotTitle(): String = s("Pilih Slot Lagu Asli", "Choose Original Song Slot")
    fun slotInUseTag(): String = s("Dipakai", "In use")
    fun replaceTargetLabel(slotName: String): String = s("Ganti: $slotName", "Replace: $slotName")

    fun radioOneChannelWarning(): String = s(
        "1 channel 1x edit, aktifkan backup otomatis direkomendasikan",
        "1 channel per edit, enabling auto-backup is recommended"
    )
    fun btnEnableBackup(): String = s("Aktifkan", "Enable")
    fun step3Title(): String = s("Proses & Simpan Langsung", "Process & Save Directly")
    fun step3Desc(): String = s(
        "Konversi MP3 ke AWC Opus 48 kHz terenkripsi RSXXTEA, susun ulang arsip RPF7, dan langsung timpa file asli (backup otomatis dibuat lebih dulu jika aktif).",
        "Converts MP3 to RSXXTEA-encrypted 48 kHz Opus AWC, rebuilds RPF7, and writes directly to the original file (auto-backup runs first when enabled)."
    )
    fun btnProcess(): String = s("Proses & Simpan Langsung", "Process & Save Directly")
    fun btnCancel(): String = s("Batalkan", "Cancel")
    fun autoBackupTitle(): String = s("Backup Otomatis", "Auto Backup")
    fun autoBackupDesc(): String = s(
        "Simpan salinan file .rpf asli ke folder \"audio converter backup\" sebelum menimpa file asli.",
        "Save a copy of the original .rpf into the \"audio converter backup\" folder before overwriting it."
    )
    fun autoBackupSaved(location: String): String = s(
        "Backup otomatis tersimpan: $location",
        "Auto backup saved: $location"
    )
    fun autoBackupFailed(reason: String): String = s(
        "Backup otomatis gagal: $reason",
        "Auto backup failed: $reason"
    )
    fun errOutOfMemory(): String = s(
        "Memori perangkat tidak cukup. Coba kurangi jumlah lagu atau tutup aplikasi lain.",
        "Not enough memory on this device. Try fewer songs or close other apps."
    )

    fun step4Title(): String = s("Perubahan Tersimpan Langsung", "Saved Directly to Original")
    fun step4Desc(): String = s(
        "Arsip stasiun asli sudah diperbarui dan diverifikasi. Kamu bisa langsung memasang/menjalankan game.",
        "The original station archive has been updated and verified. Ready to launch the game."
    )
    fun step4FallbackTitle(): String = s("Simpan Salinan Hasil", "Save Output Copy")
    fun step4FallbackDesc(): String = s(
        "Penyimpanan sumber menolak tulis langsung. Simpan salinan arsip hasil secara manual.",
        "Source storage rejected direct writing. Save a copy of the rebuilt archive manually."
    )
    fun btnSave(): String = s("Simpan Salinan .RPF", "Save Copy .RPF")
    fun directSavedOk(name: String): String = s(
        "File asli $name berhasil diperbarui langsung!",
        "Original file $name updated directly!"
    )
    fun directSaveFallbackNotice(reason: String): String = s(
        "Tulis langsung gagal ($reason). Gunakan tombol 'Simpan Salinan .RPF' di bawah.",
        "Direct write failed ($reason). Use the 'Save Copy .RPF' button below."
    )
    fun savedOk(): String = s("Berhasil disimpan!", "Saved successfully!")
    fun howtoTitle(): String = s("Cara Memasang ke Game", "How to Install into Game")
    fun howtoBody(fileName: String, friendly: String): String = s(
        "1. Buka Android/data/com.thegwchr.fuzzy/files/game/android/audio/sfx/\n" +
            "2. Ubah nama $fileName lama menjadi $fileName.bak (cadangan).\n" +
            "3. Salin file $fileName hasil tadi ke folder sfx tersebut.\n" +
            "4. Jalankan game dan dengarkan $friendly. Judul lagu di layar tetap nama asli (normal).",
        "1. Open Android/data/com.thegwchr.fuzzy/files/game/android/audio/sfx/\n" +
            "2. Rename the original $fileName to $fileName.bak (backup).\n" +
            "3. Copy your newly saved $fileName into that sfx folder.\n" +
            "4. Launch the game and tune to $friendly. On-screen track titles stay original (normal)."
    )

    // Validation & status
    fun checkingFile(): String = s("Memeriksa file stasiun…", "Checking station file…")
    fun validFileHead(): String = s("Valid", "Valid")
    fun stationMixInfo(segments: Int, parts: Int): String = s(
        "Stasiun campuran DJ — $segments segmen ($parts bagian). Maks 40 lagu, urutan daftar = urutan putar.",
        "DJ mix station — $segments segments ($parts parts). Max 40 songs, list order = play order."
    )
    fun stationSlotsInfo(slots: Int): String = s(
        "Memiliki $slots slot lagu.",
        "Contains $slots song slots."
    )
    fun progressStart(): String = s("Memulai…", "Starting…")
    fun progressPreparing(a: Int, b: Int): String = s("Menyiapkan lagu $a dari $b…", "Preparing song $a of $b…")
    fun progressProcessing(a: Int, b: Int): String = s("Mengenkode lagu $a dari $b…", "Encoding song $a of $b…")
    fun progressAssembling(): String = s("Menyusun arsip RPF hasil…", "Assembling output RPF…")
    fun progressDone(): String = s("Selesai! Lanjut simpan hasil.", "Done! Proceed to save output.")
    fun processCancelled(): String = s("Proses dibatalkan.", "Process cancelled.")

    // Refusals & errors
    fun cancelled(): String = s("Dibatalkan", "Cancelled")
    fun errNoSongs(): String = s("Belum ada lagu yang dipilih.", "No songs have been selected yet.")
    fun errStationUnreadable(): String = s("File stasiun tidak terbaca.", "Station file could not be read.")
    fun errResourceEntries(): String = s(
        "File stasiun ini tidak didukung (ada entri resource).",
        "This station file is not supported (contains resource entries)."
    )
    fun errSongTooShort(name: String): String = s(
        "Lagu \"$name\" terlalu pendek atau tidak terbaca.",
        "Song \"$name\" is too short or unreadable."
    )
    fun errSongUnreadable(name: String): String = s(
        "Lagu \"$name\" tidak bisa didekode. Coba file MP3 standar.",
        "Song \"$name\" could not be decoded. Try a standard MP3 file."
    )
    fun errSlotMarkers(slot: String): String = s(
        "Penanda waktu slot $slot berubah jumlah; proses dihentikan demi keamanan.",
        "Timing markers on slot $slot changed count; stopped for safety."
    )
    fun errPartMarkers(part: String): String = s(
        "Penanda batas bagian $part berubah jumlah; proses dihentikan demi keamanan.",
        "Boundary markers on part $part changed count; stopped for safety."
    )
    fun errTocSelfCheck(): String = s("Enkripsi TOC NG gagal cek diri.", "NG TOC encryption failed self-check.")
    fun errNoOpusEncoder(): String = s(
        "Encoder Opus bawaan Android (audio/opus) tidak tersedia di perangkat ini. Dibutuhkan Android 10+ (API 29+).",
        "Android's built-in Opus encoder (audio/opus) is unavailable on this device. Android 10+ (API 29+) is required."
    )
    fun errNgKeysMissing(): String = s(
        "WorldWide FM (RADIO_13_JAZZ.rpf) memakai enkripsi NG. Impor 4 file kunci NG di tab Setelan terlebih dahulu.",
        "WorldWide FM (RADIO_13_JAZZ.rpf) uses NG encryption. Import the 4 NG key files in Settings first."
    )
    fun errTrimMix(extra: Int): String = s(
        "Stasiun campuran maksimal 40 lagu — $extra lagu terakhir dikeluarkan.",
        "Mix stations allow at most 40 songs — last $extra songs removed."
    )
    fun errTrimSlots(slots: Int, extra: Int): String = s(
        "Stasiun ini punya $slots slot — $extra lagu terakhir dikeluarkan.",
        "This station has $slots slots — last $extra songs removed."
    )
    fun errTooManySongs(max: Int, extra: Int): String = s(
        "Maksimal $max lagu — $extra lagu terakhir tidak ditambahkan.",
        "Maximum $max songs — last $extra songs not added."
    )
    fun refMix(name: String): String = s(
        "File ini stasiun $name — campuran DJ belum didukung.",
        "This is $name — DJ mix is not supported yet."
    )
    fun refTalk(name: String): String = s(
        "File ini stasiun obrolan $name — tidak ada lagu yang bisa diganti.",
        "This is talk station $name — no songs to replace."
    )
    fun refEncryptedNamed(name: String): String = s(
        "File ini stasiun $name — terkunci (terenkripsi).",
        "This is $name — locked (encrypted)."
    )
    fun refOther(name: String): String = s(
        "File ini bukan stasiun lagu ($name).",
        "This file is not a music station ($name)."
    )
    fun refEncrypted(): String = s(
        "File RPF ini terenkripsi dan tidak bisa dibuka aplikasi.",
        "This RPF file is encrypted and cannot be opened."
    )
    fun refUnknown(): String = s(
        "File tidak dikenali sebagai stasiun GTA V yang didukung. Pilih dari folder sfx (mis. RADIO_02_POP.rpf).",
        "File not recognized as a supported GTA V station. Choose from the sfx folder (e.g. RADIO_02_POP.rpf)."
    )
    fun errStorageFull(): String = s(
        "Penyimpanan penuh — kosongkan ruang dulu lalu coba lagi.",
        "Storage is full — free up space and try again."
    )
    fun errSaveFailed(): String = s("Gagal menyimpan hasil.", "Failed to save output.")

    // AWC Tools tab
    fun toolsTitle(): String = s("Alat MP3 → AWC & Inspeksi RPF", "MP3 → AWC & RPF Inspector")
    fun converterTitle(): String = s("Konversi MP3 ke .AWC", "Convert MP3 to .AWC")
    fun converterDesc(): String = s(
        "Ubah file audio (MP3/M4A/WAV/OGG/FLAC) langsung menjadi .awc Opus 48 kHz terenkripsi RSXXTEA. Opsional: lampirkan .awc asli sebagai template channel ID & marker.",
        "Convert any audio file (MP3/M4A/WAV/OGG/FLAC) directly to RSXXTEA-encrypted 48 kHz Opus .awc. Optional: attach an original .awc template to preserve channel IDs & markers."
    )
    fun btnPickAudio(): String = s("Pilih Audio", "Pick Audio")
    fun btnPickTemplate(): String = s("Template .AWC (Opsional)", "Template .AWC (Optional)")
    fun btnClearTemplate(): String = s("Hapus", "Clear")
    fun btnConvertAwc(): String = s("Konversi ke .AWC", "Convert to .AWC")
    fun btnSaveAwc(): String = s("Simpan .AWC", "Save .AWC")
    fun convertingLabel(): String = s("Mengonversi ke AWC Opus…", "Converting to Opus AWC…")
    fun convertSuccess(): String = s("File .awc siap disimpan!", ".awc file ready to save!")

    fun inspectorTitle(): String = s("Inspektor Arsip RPF", "RPF Archive Inspector")
    fun inspectorDesc(): String = s(
        "Buka arsip .rpf OPEN untuk melihat daftar file .awc, ukuran, offset 512B, codec, dan mengekstraknya.",
        "Open any OPEN .rpf archive to inspect .awc entries, sizes, 512B offsets, codecs, and extract them."
    )
    fun btnInspectRpf(): String = s("Buka .RPF", "Open .RPF")
    fun inspectorEmpty(): String = s(
        "Belum ada arsip dibuka. Pilih file .rpf untuk melihat isinya.",
        "No archive opened yet. Choose an .rpf file to inspect its contents."
    )
    fun btnExtract(): String = s("Ekstrak", "Extract")

    // Stations tab
    fun stationsTitle(): String = s("Direktori Stasiun GTA V", "GTA V Station Directory")
    fun stationsSearchHint(): String = s("Cari stasiun atau file .rpf…", "Search station or .rpf file…")
    fun badgeDiscrete(): String = s("SLOT", "SLOTS")
    fun badgeMix(): String = s("MIX DJ", "DJ MIX")
    fun badgeNg(): String = s("NG MIX", "NG MIX")
    fun badgeUnsupported(): String = s("NON-LAGU", "N/A")
    fun slotListTitle(): String = s("Daftar Slot / Bagian Asli", "Original Slots / Parts")
    fun back(): String = s("Kembali", "Back")

    // Settings tab
    fun settingsTitle(): String = s("Pengaturan & Mesin", "Settings & Engine")
    fun langTitle(): String = s("Bahasa Tampilan", "Display Language")
    fun themeTitle(): String = s("Tema Konsol", "Console Theme")
    fun themeDark(): String = s("Gelap (Studio)", "Dark (Studio)")
    fun themeLight(): String = s("Terang", "Light")
    fun bitrateTitle(): String = s("Bitrate Opus (per kanal)", "Opus Bitrate (per channel)")
    fun bitrateDesc(): String = s(
        "64 kbps direkomendasikan (seimbang kualitas & ukuran untuk GTA V).",
        "64 kbps recommended (matches proven GTA V build balance)."
    )
    fun engineTitle(): String = s("Status Mesin Audio", "Audio Engine Status")
    fun ngTitle(): String = s("Kunci NG (WorldWide FM)", "NG Key Assets (WorldWide FM)")
    fun ngDesc(): String = s(
        "Opsional: impor 4 file biner NG untuk membuka RADIO_13_JAZZ.rpf.",
        "Optional: import the 4 NG binary assets to unlock RADIO_13_JAZZ.rpf."
    )
    fun btnImportNg(): String = s("Impor File", "Import")
    fun btnClearNg(): String = s("Hapus Semua Kunci NG", "Clear NG Keys")
    fun loaded(): String = s("Siap", "Loaded")
    fun missing(): String = s("Belum ada", "Missing")
    fun aboutTitle(): String = s("Tentang Audio Converter", "About Audio Converter")
    fun aboutBody(): String = s(
        "Alat native Android untuk mengganti audio/radio GTA V dari MP3 menjadi .awc di dalam arsip .rpf, lengkap dengan backup otomatis ke folder \"audio converter backup\".",
        "Native Android tool for replacing GTA V radio/audio from MP3 into .awc inside .rpf archives, with automatic backup to the \"audio converter backup\" folder."
    )
}
