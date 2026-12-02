# JS Albion Online Scan (Android)

Ứng dụng Android chạy nền (`VpnService`, **không cần root**) giúp quét thụ động giá chợ khi bạn đang chơi **Albion Online** trên điện thoại và tự động đẩy dữ liệu trực tiếp về **Bot Discord JOY (Trung tâm thương mại TNC)**.

## Tính năng chính
- **1 nút bấm chạy nền** (`▶️ BẮT ĐẦU QUÉT` / `⏹️ DỪNG QUÉT`) với thông báo Foreground Service.
- **Chỉ lọc riêng gói tin của game Albion Online** (`com.albiononline`), không ảnh hưởng tới các ứng dụng khác trên điện thoại.
- **Giải mã thụ động Photon UDP (port 5056)**: Tự nhận diện thành phố (6 Royal Cities, Brecilien, Black Market) và gom batch gửi về Bot JOY mỗi 5 giây.
- **Tự động build file `.apk`** trên GitHub Actions mỗi khi push lên `main`.

## Cách thiết lập & sử dụng
1. **Trên Render (Bot JOY)**:
   - Vào **Environment** của dịch vụ `joy` trên Render, thêm biến môi trường:
     - `ALBION_INGEST_KEY` = `<mã bí mật bạn tự đặt, VD: tnc_scan_2026>`
   - Lưu để Render khởi động lại.
2. **Tạo Repo GitHub & Tải file `.apk`**:
   - Tạo repo mới trên GitHub (VD: `JS-Albion-Online-Scan`) và push thư mục dự án này lên nhánh `main`.
   - Vào tab **Actions** trên GitHub → chọn workflow **Build Android APK** → tải file **`JS-Albion-Online-Scan-APK`** (bên trong có `JS-Albion-Online-Scan.apk`) về điện thoại và cài đặt.
3. **Chạy trên điện thoại**:
   - Mở **JS Albion Online Scan**, nhập đúng mã `ALBION_INGEST_KEY` vừa đặt trên Render.
   - Bấm **`▶️ BẮT ĐẦU QUÉT`** → cấp quyền VPN → mở game Albion Online và lướt chợ bình thường!
