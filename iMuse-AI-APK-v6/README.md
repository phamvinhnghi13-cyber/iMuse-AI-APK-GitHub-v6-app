# iMuse AI v1.1.7 Unlimited — Android APK (Tự động cập nhật & Cài đè giữ dữ liệu)

## Tính năng Tự động cập nhật (OTA) ở bản v1.1.7
- **Chữ ký cố định (`app/imuse.keystore`):** Mọi bản build sau này trên GitHub Actions đều dùng chung 1 chữ ký số, đảm bảo Android luôn cho phép **cài đè trực tiếp mà giữ nguyên 100% dữ liệu** (tài khoản Muse, Gemini API Key, nhân vật MC, thư viện).
- **Tự kiểm tra & cài đè trong app:** Mỗi khi mở app (hoặc bấm **🔄 Kiểm tra & Cập nhật ngay** trong tab **Cài đặt**), app tự kiểm tra bản phát hành mới nhất trên **GitHub Releases**, tải file `.apk` và mở trình cài đặt ngay trên điện thoại.
- **Tự động phát hành Release trên GitHub:** Khi bạn tăng `versionName` và `versionCode` trong `app/build.gradle` (ví dụ lên `1.1.8` / `118`) rồi push lên nhánh `main`, GitHub Actions tự build APK và tạo bản Release mới để các máy đang cài app tự nhận thông báo cập nhật.
