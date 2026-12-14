# 🍽️ BookTable

Ứng dụng Android **đặt bàn nhà hàng / quán cà phê**: đặt cọc VietQR, nhận vé QR, check-in tại quán, được chỉ đường tới đúng phòng đã đặt, gọi món tại bàn và theo dõi món theo thời gian thực.

> Đồ án môn Lập trình di động, lớp 126LTTD03-T7, GV Đỗ Phú Huy.
> Một app duy nhất, **2 vai trò**: Khách hàng và Chủ quán (đăng nhập xong app tự chuyển giao diện theo vai trò).

---

## 📌 Mục lục

1. [Cài đặt và chạy](#-cài-đặt-và-chạy)
2. [Tài khoản demo](#-tài-khoản-demo)
3. [Hướng dẫn demo nhanh (đọc phần này trước)](#-hướng-dẫn-demo-nhanh)
4. [3 loại mã QR trong app](#-3-loại-mã-qr-trong-app)
5. [Tính năng](#-tính-năng)
6. [Dữ liệu Firestore](#-dữ-liệu-firestore)
7. [Công nghệ và cấu trúc](#-công-nghệ-và-cấu-trúc)
8. [Thành viên](#-thành-viên)

---

## 🚀 Cài đặt và chạy

1. Cài **Android Studio** bản mới nhất.
2. Giải nén file zip (hoặc `git clone https://github.com/LeHai1004/QuanLyDatLichVaDatBan.git`).
3. Mở thư mục project bằng Android Studio, đợi **Gradle sync** xong.
4. Kiểm tra file `app/google-services.json` đã có sẵn (bản nộp đã kèm, **không cần cấu hình Firebase thêm**).
5. Chọn máy ảo hoặc máy thật (Android 8.0+), bấm **Run ▶**.

> ⚠️ Máy cần **có Internet** vì app dùng Firebase. Dữ liệu mẫu (3 quán, bàn, món, voucher, bản đồ) **đã có sẵn trên Firestore**, thầy không cần nạp thêm.

**Cài file `app-release.aab`**: file này dùng để nộp/phát hành. Để cài thử nhanh, nên chạy trực tiếp từ Android Studio như trên.

---

## 🔑 Tài khoản demo

| Vai trò    | Email                | Mật khẩu |
| ---------- | -------------------- | -------- |
| Khách hàng | `khach@booktable.vn` | `123456` |
| Chủ quán   | `chu@booktable.vn`   | `123456` |

Cách thử đủ luồng: mở **2 thiết bị / 2 máy ảo**, một máy đăng nhập khách, một máy đăng nhập chủ quán. Nếu chỉ có 1 máy thì đăng xuất rồi đăng nhập lại tài khoản kia.

---

## 🎬 Hướng dẫn demo nhanh

### Phần 1: Khách đặt bàn (tài khoản khách)

1. Đăng nhập khách → **Home** → chọn một quán → **Đặt bàn**.
2. Chọn ngày, giờ, số khách → chọn bàn / phòng → (tùy chọn) chọn món đặt trước → **Giỏ hàng**.
3. **Thanh toán**: cọc **100.000đ** qua VietQR. Có thể nhập **voucher** hoặc dùng điểm thành viên.
   - Giữ chỗ **10 phút**, quá hạn đơn tự hết hạn.
   - Khi demo, dùng nút xác nhận thanh toán thủ công thay cho chuyển khoản thật.
4. Nhận **vé QR** (màn _BookingQR_). Đơn chuyển sang trạng thái chờ chủ quán xác nhận.

### Phần 2: Chủ quán xác nhận (tài khoản chủ quán)

1. Đăng nhập chủ quán → **Danh sách đặt bàn** → mở đơn mới → **Xác nhận** (hoặc Từ chối, hệ thống hoàn cọc).
2. Khách nhận thông báo "đơn đã được xác nhận".

### Phần 3: Khách đến quán (check-in)

1. Khách vào tab **Check-in** ở thanh dưới → quét **mã vị trí** dán ở cửa quán.
   - Không có camera hoặc không quét được: bấm **Nhập mã thủ công** và nhập: `r1_qr_door` (Cửa chính của quán r1).
2. App check-in thành công, hiện **bản đồ trong nhà**: chấm xanh là vị trí khách, đường dẫn tới đúng bàn / phòng đã đặt.
3. Có thể quét thêm mã ở cầu thang (ví dụ `r1_qr_stairs2`) để app cập nhật vị trí.

### Phần 4: Chủ quán đón khách

1. Chủ quán → **Quét vé** → quét **vé QR trên máy khách**.
   - Không quét được: bấm **Nhập mã thủ công** và nhập mã vé của đơn, dạng `BT_<id đơn>` (hiển thị ngay dưới vé QR trên máy khách).
2. Đơn chuyển sang **Đang phục vụ**.

### Phần 5: Gọi món tại bàn, bếp làm món (realtime)

1. Khách (đang ăn) vào tab **Check-in** → thấy 2 nút: **Gọi món cho bàn của tôi** và **Gọi nhân viên**. Home cũng hiện banner "Bạn đang ở Bàn X".
2. Bấm **Gọi món cho bàn của tôi** (hoặc quét **QR bàn**, hoặc nhập mã bàn thủ công) → chọn món → gửi.
3. Chủ quán / bếp thấy món mới → đổi trạng thái: **Đang nấu → Đã xong → Đã ra món**.
4. Máy khách **tự cập nhật ngay**, không cần tải lại (Firestore listener).
5. Khách bấm **Gọi nhân viên** (phục vụ / xin nước / tính tiền) → chủ quán nhận ở màn _Yêu cầu gọi phục vụ_.

### Phần 6: Thanh toán và tích điểm

1. Chủ quán → **Checkout**: tổng tiền **trừ tiền cọc**, voucher, điểm.
2. Có thể **chia hóa đơn** (chia đều / theo món), mỗi người trả phần mình.
3. Thanh toán xong: khách được **cộng điểm** (hạng Đồng / Bạc / Vàng), rồi **đánh giá** quán.

---

## 📷 3 loại mã QR trong app

App có 3 loại mã, **mục đích và người quét khác nhau**. Loại nào cũng có **nút nhập mã thủ công** phòng khi camera quét không ổn định.

| Loại          | Dán / hiển thị ở đâu             | Ai quét  | Để làm gì                                        | Mã nhập thủ công (ví dụ)      |
| ------------- | -------------------------------- | -------- | ------------------------------------------------ | ----------------------------- |
| **QR vị trí** | Cửa quán, từng tầng              | Khách    | Check-in, app biết khách đang ở đâu để chỉ đường | `r1_qr_door`, `r1_qr_stairs2` |
| **Vé QR**     | Trên máy khách (sau khi đặt bàn) | Chủ quán | Xác nhận đúng khách đã đặt, bắt đầu phục vụ      | `BT_<id đơn>`                 |
| **QR bàn**    | Dán trên bàn                     | Khách    | Gọi món / gọi nhân viên cho đúng bàn             | `<mã bàn, ví dụ r1_t2>`       |

Tóm tắt: **khách quét QR vị trí để vào quán → chủ quán quét vé của khách để nhận khách → khách quét QR bàn để gọi món.**

---

## ✨ Tính năng

| Khách hàng                                          | Chủ quán / bếp                  |
| --------------------------------------------------- | ------------------------------- |
| Tìm quán, lọc, xem chi tiết                         | Dashboard, thống kê, hồ sơ quán |
| Đặt bàn, chọn bàn / phòng, đặt món trước (tùy chọn) | Nhận đơn, xác nhận / từ chối    |
| Đặt cọc VietQR, nhận vé QR                          | Quét vé QR, checkout            |
| Check-in QR + **bản đồ chỉ đường trong quán**       | Quản lý bàn, thực đơn, đánh giá |
| Gọi món bằng QR bàn, **trạng thái món realtime**    | Bếp đổi trạng thái món          |
| Voucher, tích điểm, hạng thành viên                 | Yêu cầu gọi phục vụ             |
| Yêu thích, đặt lại đơn cũ                           | Danh sách chờ                   |
| Chia hóa đơn, mời bạn vào cùng đơn                  | Thông báo realtime              |
| Danh sách chờ, nhắc lịch đặt bàn (WorkManager)      |                                 |

### Vòng đời đơn đặt bàn

`PENDING → WAITING → CONFIRMED → CHECKED_IN → SERVING → PAID → COMPLETED`
Nhánh khác: `EXPIRED` (quá 10 phút chưa cọc), `REJECTED` (chủ quán từ chối), `CANCELLED`, `NO_SHOW` (quá giờ 15 phút).

### Vòng đời một món

`WAITING (chờ) → COOKING (đang nấu) → DONE (đã xong) → SERVED (đã ra món)`

Nguyên tắc: trạng thái chỉ được đổi qua **một hàm duy nhất trong Repository**; tiền lưu kiểu số nguyên `Long` (đồng).

---

## 🗄️ Dữ liệu Firestore

Dữ liệu mẫu đã có sẵn trên Firestore (3 quán, mỗi quán có bàn, phòng, tầng, thực đơn, voucher).

| Hạng mục | Nội dung |
|---|---|
| Firebase project | `BookTable` (ID: `booktable-39eaa`), gói Spark (miễn phí) |
| Dịch vụ dùng | Authentication (email + mật khẩu), Cloud Firestore, Storage |
| Link Console | https://console.firebase.google.com/project/booktable-39eaa |

### 👨‍🏫 Dành cho giảng viên xem dữ liệu
Email `huydophu@ute.edu.vn` đã được cấp quyền **Viewer** trên project. Cách xem:
1. Đăng nhập Google bằng email trên, mở link Console ở bảng trên.
2. Vào **Firestore Database → Data** để xem các collection.
3. Vào **Authentication → Users** để xem tài khoản demo.

> Chạy app **không cần** vào Console: file `app/google-services.json` đã kèm trong bản nộp.

| Collection                 | Lưu gì                                                                            |
| -------------------------- | --------------------------------------------------------------------------------- |
| `users`                    | Tài khoản: tên, email, vai trò (customer / owner), điểm, hạng                     |
| `restaurants`              | Quán: tên, địa chỉ, tọa độ, giờ mở cửa, tiền cọc                                  |
| `menuItems`                | Món của từng quán: tên, giá, nhóm món, còn / hết                                  |
| `bookings`                 | Đơn đặt bàn: khách, quán, bàn, ngày giờ, số khách, tiền cọc, trạng thái, mã vé QR |
| `tableSlots`               | Giữ chỗ theo bàn, ngày, giờ (chống đặt trùng)                                     |
| `orderItems`               | Món khách gọi (đặt trước hoặc tại bàn) và trạng thái món                          |
| `serviceRequests`          | Yêu cầu gọi nhân viên: phục vụ, xin nước, tính tiền                               |
| `payments`                 | Thanh toán: cọc, thanh toán cuối, chia hóa đơn                                    |
| `bookingGuests`            | Bạn bè được mời vào cùng đơn và phần tiền mỗi người                               |
| `vouchers`, `userVouchers` | Voucher và voucher khách đang sở hữu, đã dùng hay chưa                            |
| `loyaltyTransactions`      | Lịch sử cộng / trừ điểm thành viên                                                |
| `favorites`, `waitlist`    | Quán yêu thích; danh sách chờ khi hết bàn                                         |
| `qrLocations`, `mapNodes`  | QR vị trí và đồ thị đường đi cho bản đồ trong quán                                |
| `reviews`, `notifications` | Đánh giá quán; thông báo cho khách và chủ quán                                    |

---

## 🛠️ Công nghệ và cấu trúc

**Công nghệ:** Kotlin · Android (XML + ViewBinding) · Firebase (Authentication, Firestore, Storage) · VietQR · WorkManager · mô hình MVVM + Repository.

**Kiến trúc:** UI → ViewModel → Repository → Firebase (UI không gọi Firestore trực tiếp).

```
app/src/main/java/com/ute/quanlydatban/
├── data/       # model, repository
├── ui/         # customer, owner
├── viewmodel/
├── util/
└── work/       # WorkManager (nhắc lịch đặt bàn)
```

**Quy trình Git:** `main` (bản nộp, có tag) ← `develop` ← `feature/*`, `fix/*`, `docs/*`. Chỉ merge qua Pull Request (Merge commit).

---

## 👥 Thành viên

| Họ tên                     | Phụ trách                                                            |
| -------------------------- | -------------------------------------------------------------------- |
| Lê Hoàng Hải (nhóm trưởng) | Booking, Payment, gọi món QR bàn, trạng thái món realtime, nhắc lịch |
| Trương Văn Quang           | Check-in, bản đồ chỉ đường, chia hóa đơn, mời bạn, danh sách chờ     |
| Lê Thế Duy                 | Tài khoản, Home, voucher, tích điểm, yêu thích                       |
