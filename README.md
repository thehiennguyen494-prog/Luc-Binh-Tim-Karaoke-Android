# Nhạc Sống Karaoke TV (Android 4.4+ / API 19+)

Ứng dụng Karaoke dành cho **Android Box (từ Android 4.4 KitKat đến Android 14)** với màn hình chờ quét QR **Chủ phòng / Khách** giống giao diện mẫu.

## Tính năng chính
1. **Màn hình chờ QR Chủ phòng**:
   - Tạo mã phòng 4 số (`Phòng: XXXX`) và mã QR nhận quyền **Chủ phòng**.
   - Điện thoại đầu tiên quét mã trở thành **Chủ phòng** (có toàn quyền Phát/Dừng, Hát lại, Qua bài, Ưu tiên/Xóa bài, mở QR mời bạn bè).
   - Nút **🔄 Đổi Chủ** để cấp lại mã phòng mới và nút **⛶ Toàn màn hình** trên thanh tiêu đề.
2. **Tìm YouTube Karaoke trực tiếp trên điện thoại**:
   - Điện thoại chỉ cần gõ tên bài hát (VD: *"Đắp mộ cuộc tình"*) để tìm kiếm YouTube Karaoke kèm ảnh thumbnail, bấm **+ Chọn** hoặc **⬆ Ưu tiên** — không cần tự đi copy link.
3. **Phát nhạc từ USB / Bộ nhớ máy**:
   - Quét video/nhạc từ bộ nhớ và USB (`/storage/*`, `/mnt/*`), phát mượt qua **ExoPlayer 2.18.7**.
4. **Tương thích Android 4.4**:
   - `minSdk = 19`, bật `MultiDex` để chạy ổn định trên Android 4.4.
   - Trên Android 5.0+ phát YouTube trực tiếp trong app; trên Android 4.4 tự mở sang ứng dụng YouTube / SmartTube để không bị lỗi WebView cũ.

## Cách xuất file `.apk`
1. Mở **Android Studio** → **Open** → chọn thư mục `NhacSongKaraoke-Android`.
2. Đợi Gradle Sync xong (cần **Android SDK Platform 33**).
3. Chọn **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. File APK nằm tại `app/build/outputs/apk/debug/app-debug.apk`.
