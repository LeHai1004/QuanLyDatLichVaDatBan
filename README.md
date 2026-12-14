# 🍽️ BookTable

Ứng dụng Android đặt bàn nhà hàng / quán cà phê: đặt cọc VietQR, check-in bằng QR, chỉ đường trong quán, gọi món tại bàn, theo dõi món realtime.

> Đồ án môn Lập trình di động, lớp 126LTTD03-T7, GV Đỗ Phú Huy.

## ✨ Tính năng nổi bật

| Khách hàng                                               | Chủ quán / bếp                  |
| -------------------------------------------------------- | ------------------------------- |
| Tìm quán, đặt bàn, đặt cọc VietQR, vé QR                 | Nhận đơn, xác nhận / từ chối    |
| Bản đồ chỉ đường trong quán                              | Quét vé QR, checkout            |
| Gọi món bằng QR bàn, xem trạng thái món realtime         | Quản lý bàn, thực đơn, đánh giá |
| Voucher, tích điểm thành viên                            | Bếp đổi trạng thái món          |
| Yêu thích, đặt lại, chia hóa đơn, mời bạn, danh sách chờ | Yêu cầu gọi phục vụ             |

## 🛠️ Công nghệ

Kotlin · Android (XML + ViewBinding) · Firebase (Authentication, Firestore, Storage) · VietQR · MVVM + Repository

## 🚀 Cách chạy

1. Cài **Android Studio** bản mới nhất.
2. Giải nén file zip (hoặc `git clone https://github.com/LeHai1004/QuanLyDatLichVaDatBan.git`).
3. Mở thư mục project bằng Android Studio, đợi **Gradle sync** xong.
4. Kiểm tra file `app/google-services.json` đã có sẵn (bản zip nộp kèm file này, không cần cấu hình thêm).
5. Chọn máy ảo hoặc máy thật (Android 8.0+), bấm **Run ▶**.

> ⚠️ Máy cần **có kết nối Internet** vì app dùng Firebase. Dữ liệu mẫu (quán, bàn, món, voucher) đã có sẵn trên Firestore.

## 🔑 Tài khoản demo

| Vai trò    | Email                | Mật khẩu |
| ---------- | -------------------- | -------- |
| Khách hàng | `khach@booktable.vn` | `123456` |
| Chủ quán   | `chu@booktable.vn`   | `123456` |

## 🗂️ Cấu trúc thư mục

```
app/src/main/java/com/ute/quanlydatban/
├── data/       # model, repository
├── ui/         # customer, owner
├── viewmodel/
├── util/
└── work/       # WorkManager (nhắc lịch đặt bàn)
```

## 👥 Thành viên

| Họ tên                     | Phụ trách                                                            |
| -------------------------- | -------------------------------------------------------------------- |
| Lê Hoàng Hải (nhóm trưởng) | Booking, Payment, gọi món QR bàn, trạng thái món realtime, nhắc lịch |
| Trương Văn Quang           | Check-in, bản đồ chỉ đường, chia hóa đơn, mời bạn, danh sách chờ     |
| Lê Thế Duy                 | Tài khoản, Home, voucher, tích điểm, yêu thích                       |

## 🌿 Quy trình Git

`main` (bản nộp, có tag) ← `develop` ← `feature/*`, `fix/*`, `docs/*`. Chỉ merge qua Pull Request, dùng Merge commit.
