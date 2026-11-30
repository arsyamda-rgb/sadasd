# VeyrionIdentity

Plugin administrasi Kartu Identitas Veyrion (KTP) untuk **Paper 1.21.1 / Java 21 / Maven**, dengan **ItemsAdder** sebagai resource pack manager.

> **Status verifikasi (jujur):** kode, aset, dan test ditulis lengkap, tetapi lingkungan pembuatan tidak memiliki Maven, JAR Paper API, atau jaringan.
> Yang **sudah dijalankan**: kompilasi lapisan `core`/`gui` (tanpa Bukkit), 40+ pemeriksaan logika murni (nama, umur, cooldown, radius, consent/timeout), validasi skema SQL, dan render aset/potret.
> Yang **belum pernah dijalankan**: `mvn test` (ServiceTest/GuiTest butuh sqlite-jdbc), kompilasi kelas Bukkit (`GuiManager`, `HudManager`, `KiCommand`, ...), dan pengujian di server. **JAR belum dibuat**; GitHub Actions yang akan membangunnya. Lihat "Risiko yang harus diverifikasi di server".

## Instalasi
1. Pasang ItemsAdder. Letakkan `VeyrionIdentity-1.0.0.jar` (artifact GitHub Actions) di `plugins/`.
2. Start server: plugin menyalin pack ke `plugins/ItemsAdder/contents/veyrion/` (log meminta `/iazip`).
3. Jalankan `/iazip` (atau `/iareload`) lalu minta pemain memuat ulang resource pack.
4. Beri admin permission `veyrionidentity.admin`. Trusted staff dikelola in-game: `/ki trust <player>`.

## Build
`mvn -B package` (Java 21). CI: `.github/workflows/build.yml` -> compile, test, package, upload artifact **hanya jika semuanya berhasil**.

## Command & permission
| Command | Siapa | Fungsi |
|---|---|---|
| `/ki` | semua (staff -> GUI administrasi, warga -> GUI warga) | pusat GUI |
| `/ki daftar <player>` | admin, trusted | mulai pendaftaran; target (online) mengisi formulir GUI |
| `/ki lihat <player>` | semua | minta izin 30 detik; [TERIMA]/[TOLAK] di chat |
| `/ki tunjuk` | warga ber-KTP | tampil ke semua pemain radius 5 blok; cooldown 10 dtk; Sneak menutup |
| `/ki paksa <target>` | admin, trusted | lihat tanpa izin; pemilik diberi tahu; masuk audit log |
| `/ki trust` / `untrust <player>` | **hanya admin** | kelola trusted staff; efek langsung |

Permission: `veyrionidentity.use` (default true), `veyrionidentity.admin` (default op). Peran trusted disimpan di database dan dicek ulang di server pada setiap operasi.
Fitur warga (ajukan KTP, KTP saya, ganti nama, riwayat, banding) hanya lewat GUI `/ki`; tidak ada command tambahan.

## Konfigurasi (`config.yml`)
`pending-hours` (24), `name-change-cooldown-days` (30), `appeal-cooldown-days` (7), `share.radius` (5), `share.cooldown-seconds` (10), `view-request.timeout-seconds` (30), `view-request.spam-seconds`, `hud.distance`, `hud.card-width-blocks`, `hud.fine-tune-y`, `timezone`, `itemsadder.auto-install-pack`.

## Database
SQLite WAL (`plugins/VeyrionIdentity/veyrion.db`), migrasi `db/V1__init.sql` + tabel `schema_version`. Semua operasi tulis = satu transaksi di satu koneksi yang diserialkan; keunikan dijamin index unik (UUID aktif, nama, antrean pending). Data tidak pernah dihapus (status saja). Nomor `VYR-000001` dari counter transaksional, tidak pernah dipakai ulang. Nama yang pernah terbit tetap tercadang selamanya.

## Desain visual & integrasi Diamond GUI
Paket yang diberikan ternyata **config DeluxeMenus + glyph ItemsAdder**, bukan library Java. Teknik intinya dipertahankan: latar = satu glyph 256x256 di judul inventory (`:offset_-48:` + simbol) dan item di atas slot. Plugin menerapkannya langsung dari Java (tanpa DeluxeMenus), memakai geometri slot Diamond GUI (pitch 18 px) pada varian 3 dan 6 baris.
`tools/gen_assets.py` memakai **recolor (palette swap) Diamond GUI asli**, bukan gambar ulang: ornamen sudut, border, plakat header, tonggak samping, dan grid slot tetap dari `sizes/{1..6}.png` Diamond GUI; hanya warnanya dipetakan ke palet Veyrion (parchment `#fffdf7/#f1e9d2`, emas `#b8892b/#966b1c`) lewat `tools/recolor.py`. Judul tiap halaman ditulis (font piksel) di plakat header Diamond yang lebarnya 62 px, jadi judul dibuat singkat (maks 10 karakter). Ikon tombol (26 buah) bergaya sama: border emas, isi krem, ikon cokelat tua.
Input teks memakai UI anvil vanilla (judul bergaya emas); ini satu-satunya bagian yang tidak bisa dicat.

## KTP sebagai HUD (keterbatasan teknis)
Java Edition tidak bisa menggambar HUD arbitrer dari server. Solusi: display entity (billboard, **hanya terlihat oleh penonton**) yang diposisikan tepat di depan kamera tiap tick: (1) latar = glyph ItemsAdder `ktp_card` yang dibuat dari gambar KTP master, (2) teks dinamis (TextDisplay, font piksel vanilla), (3) potret = render 3D skin (kepala-pinggang, tampak depan, yaw 16 derajat / pitch 8 derajat, termasuk lapisan topi/jaket/lengan) ditampilkan sebagai glyph piksel berwarna. Karena ini entity, ia terlihat sedikit "mengambang" saat kamera bergerak cepat, dan nomor identitas ditambahkan di footer (tidak ada di referensi).

## Risiko yang harus diverifikasi di server
1. API ItemsAdder dipanggil lewat refleksi (`FontImageWrapper.replaceFontImages`, `CustomStack.getInstance`) karena versi artefak tidak bisa saya pastikan. Jika `:offset_-48:` tidak ter-resolve, GUI tampil tanpa pergeseran latar.
2. Ukuran/posisi KTP HUD bergantung pada metrik font klien; tuning lewat `hud.*`. Perkiraan lebar teks (`TextWidths`) bisa meleset beberapa piksel.
3. Glyph `ktp_card` (380x240, ascent 200) dan `ktp_px` (9x9) belum pernah dirender in-game.
4. `PrepareAnvilEvent`/`AnvilView` dan `ClickEvent.callback` dipakai sesuai API Paper 1.21.x; belum dikompilasi.
5. Warna peta/teks tidak terpengaruh, tetapi `ktp_px` memberi celah 1 px antar-piksel (inheren glyph).
6. Penonton `/ki tunjuk` ditentukan saat command dijalankan (pemain yang masuk radius setelahnya tidak ikut melihat).
