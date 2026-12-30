# Osta P Reverse — Android BLE Tool

## Cách build file APK tự động trên GitHub
1. Tạo một repository mới trên GitHub (ví dụ: `osta-p-reverse`).
2. Giải nén toàn bộ thư mục/file trong file zip này và upload lên nhánh `main` của repository (giữ nguyên cấu trúc thư mục `.github/workflows/build-apk.yml`).
3. Vào tab **Actions** trên GitHub → chọn workflow **Build Android APK** (nếu chưa tự chạy thì bấm **Run workflow**).
4. Đợi khoảng 2–3 phút để GitHub biên dịch.
5. Khi chạy xong (dấu tích xanh), cuộn xuống mục **Artifacts** → tải **OstaPReverse-debug-apk**, giải nén ra lấy file `app-debug.apk` và cài lên điện thoại Android.
