# Bài làm CinemaBox – Database + Backend

Họ tên:
Mã sinh viên:
Lớp:

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [ ] I1  - [ ] I2  - [ ] I3  - [ ] Endpoint GET /api/rooms/{id}
- [ ] F1  - [ ] F2  - [ ] F3  - [ ] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có): (Điền Họ tên, Mã sinh viên, Lớp và tự đánh dấu phần đã xong trước mốc 1. Các lỗi cú pháp SQL ở I2, I3, F3 và các endpoint 4.1.4, 4.2.4 được hoàn thiện tiếp trong Pha 2.)

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Sử dụng **khoá bi quan (Pessimistic Locking)** với `SELECT ... FOR UPDATE` (`@Lock(LockModeType.PESSIMISTIC_WRITE)` trong `ShowtimeRepository.findByIdForUpdate`) bên trong phương thức `@Transactional` của `BookingService.create`, kết hợp ràng buộc ở mức cơ sở dữ liệu `CONSTRAINT ck_showtimes_available_seats CHECK (available_seats >= 0)` trong `schema.sql`.

- **Vì sao chọn cách này:** Khi nhiều luồng cùng đặt vé cho một suất chiếu, khoá bi quan tuần tự hoá các giao dịch trên đúng dòng `showtimes` đó cho tới khi giao dịch commit hoặc rollback. Nhờ giữ khoá trong lúc gọi `PaymentGateway.charge` (tận dụng `LOCK_TIMEOUT=10000` đã cấu hình sẵn), luồng hợp lệ tiếp theo sẽ chờ kết quả thay vì bị từ chối nhầm `409 NOT_ENOUGH_SEATS` khi giao dịch trước đó bị từ chối thanh toán và hoàn tác ghế; đồng thời hai suất chiếu khác nhau khoá hai dòng khác nhau nên không chặn nhau và không gây deadlock.
- **Đã kiểm chứng bằng:** `BookingConcurrencyTest` (chạy server Tomcat thật trên `RANDOM_PORT` với `TestRestTemplate` và `CountDownLatch` đồng loạt bắn 20 luồng vào 1 suất, 24 luồng vào 2 suất, và 10 luồng lẫn request thanh toán lỗi) và kiểm tra ràng buộc DB trực tiếp trong `BookingApiTest.coSoDuLieuTuChanSoGheAm`.

### Cách bạn hoàn tác khi thanh toán lỗi

Phương thức `BookingService.create` được đánh dấu `@Transactional` (mặc định rollback với mọi `RuntimeException`). Hệ thống kiểm tra tồn tại khách hàng, khoá và kiểm tra số ghế của suất chiếu, trừ `available_seats` xuống DB (`saveAndFlush`), rồi mới gọi `paymentGateway.charge(customerId, totalAmount)`. Khi cổng thanh toán từ chối và ném `PaymentFailedException` (một `RuntimeException`), Spring tự động **rollback toàn bộ transaction**, khôi phục `available_seats` về đúng trạng thái trước khi đặt và không ghi nhận bản ghi `Booking` nào; `GlobalExceptionHandler` bắt `PaymentFailedException` và trả HTTP `402 PAYMENT_FAILED` theo đúng định dạng `ApiError`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

1. **`SqlVerificationTest`** (kiểm thử toàn bộ 6 tệp SQL trên H2 chế độ MySQL với `schema.sql` và `data.sql`):
   - `i1_phimThang11_dungCotVaSapXep`: kiểm tra I1 đúng 3 cột `title, genre, release_date`, đúng phim tháng 11/2026 và thứ tự sắp xếp.
   - `i2_suatBuoiToi_dungCotVaSapXep`: kiểm tra I2 đúng 4 cột, suất từ 18:00:00 đến 23:59:59 và còn >= 1 ghế.
   - `i3_veKhachGold_dungCotVaSapXep`: kiểm tra I3 đúng 4 cột, JOIN đủ 4 bảng, vé CONFIRMED của khách GOLD, sắp xếp giảm dần theo `total_amount`.
   - `f1_employees_kiemTraRangBuoc`: kiểm tra `CREATE TABLE employees` tự tăng `id`, mặc định `hired_at`, cho phép `room_id` NULL, và chặn dữ liệu sai (email trùng, `room_id` không tồn tại, `role` lạ, `salary < 4.000.000`, cột bắt buộc NULL).
   - `f2_veTheoTheLoai_dungSoLieu`: kiểm tra F2 trả đủ 5 thể loại, `so_ve` không NULL và đúng cột/thứ tự.
   - `f3_khachMuaNhieu_dungSoLieu`: kiểm tra F3 lọc khách có tổng vé CONFIRMED >= 6 và đúng cột/thứ tự.
2. **`RoomAndCustomerApiTest`**:
   - `xemPhongChieu_thanhCongVaKhongTonTaiVaChuaCoSuat`: kiểm tra `GET /api/rooms/{id}` trả 200 đủ 4 trường, phòng chưa có suất trả `showtimeCount = 0`, id không tồn tại trả 404 `NOT_FOUND`.
   - `taoKhachHang_hopLeVaTrungEmailVaLoiDuLieu`: kiểm tra `POST /api/customers` trả 201 (tự trim `fullName`, mặc định `STANDARD`), trùng email trả 409 `CONFLICT`, sai validation (`fullName` < 2 ký tự sau trim, `email`, `phone`, `memberLevel` lạ) trả 400 `VALIDATION_FAILED` kèm `details`, JSON hỏng trả 400 `BAD_REQUEST`.
   - `xemChiTietVaDanhSachPhanTrangKhachHang`: kiểm tra `GET /api/customers/{id}` (200 và 404) và `GET /api/customers` (mặc định `page=0, size=8`, sắp xếp `email` tăng dần, trang vượt quá trả 200 với `content` rỗng, `page < 0` / `size > 30` / tham số không phải số trả 400 `BAD_REQUEST`).
3. **`BookingApiTest`**:
   - `datVeThanhCong_standardVaGoldGiam20PhanTramLamTronXuong`: kiểm tra đặt vé STANDARD và GOLD (giảm 20% làm tròn xuống với giá lẻ 100.001đ thành 80.000đ), trừ ghế đúng và từ chối `409 NOT_ENOUGH_SEATS` khi vượt số ghế còn lại.
   - `datVeSaiDuLieuVaKhongTonTai_khongLamDoiDuLieu`: kiểm tra `quantity` ngoài `[1, 6]` trả 400 `VALIDATION_FAILED`, `customerId`/`showtimeId` không tồn tại trả 404 `NOT_FOUND`, dữ liệu suất chiếu không đổi.
   - `thanhToanBiTuChoi_tra402VaHoanTacDuLieu`: đặt vé tổng tiền 1.250.000đ (> 1.000.000đ), kiểm tra trả 402 `PAYMENT_FAILED`, `available_seats` giữ nguyên và không có vé CONFIRMED mới.
   - `huyVeConfirmed_traLaiGheVaChanHuyLanHai`: kiểm tra `POST /api/bookings/{id}/cancel` trả 200 `CANCELLED` và hoàn ghế; huỷ lần 2 trả 409 `INVALID_STATE` không cộng trùng ghế; id không tồn tại trả 404 `NOT_FOUND`.
   - `coSoDuLieuTuChanSoGheAm`: kiểm tra ràng buộc `CHECK (available_seats >= 0)` trực tiếp trong DB chặn cập nhật số ghế âm.
4. **`BookingConcurrencyTest`** (chạy Tomcat thật trên `RANDOM_PORT`):
   - `nhieuLuongCungDatMotSuat_banDungBangSoGheVaKhongTuChoiNham`: 20 luồng đồng thời đặt 1 vé vào suất có 10 ghế -> đúng 10 request 201 và 10 request 409 `NOT_ENOUGH_SEATS`, `available_seats = 0`, tổng vé `CONFIRMED = 10` đều có `paymentRef`.
   - `nhieuLuongCungDatHaiSuat_khongSuatNaoBanVuot`: 24 luồng đồng thời đặt vào 2 suất (6 ghế và 5 ghế) -> không suất nào bán vượt hoặc lỗi khoá.
   - `dongThoiLanThanhToanBiTuChoi_maTraVeVaDuLieuVanDung`: 6 luồng đặt 1 vé hợp lệ (400.000đ) và 4 luồng đặt 3 vé vượt hạn mức (1.200.000đ) chạy đồng thời trên suất 10 ghế -> 6 request trả 201, 4 request trả 402 `PAYMENT_FAILED`, số ghế còn đúng 4 và tổng vé `CONFIRMED = 6`.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Cách chống race condition và hoàn tác khi `FakePaymentGateway.charge()` mất 80ms và có thể ném `PaymentFailedException` | Gợi ý dùng `@Lock(LockModeType.PESSIMISTIC_WRITE)` (`SELECT ... FOR UPDATE`) trên `Showtime` kết hợp `@Transactional` của Spring để tự rollback khi ném `PaymentFailedException`, thay vì chỉ cập nhật nguyên tử hoặc nhả khoá trước khi gọi cổng thanh toán | **Giữ** khoá bi quan `PESSIMISTIC_WRITE` + `@Transactional` và **bổ sung** kiểm tra tồn tại `Customer` trước khi lấy khoá `Showtime` để request lỗi 404 thoát nhanh không chờ khoá. **Kiểm chứng:** đã chạy `BookingConcurrencyTest` (20 luồng/1 suất, 24 luồng/2 suất, và 10 luồng lẫn giao dịch 402) trên Tomcat + H2 thật, 100% luồng hợp lệ đặt thành công không bị từ chối nhầm và không bán vượt ghế. |
| 2 | Cách xử lý validation `fullName` (2–80 ký tự sau trim), `memberLevel` lạ không lỗi 500, và định dạng `ApiError` đồng nhất | Gợi ý trim `fullName` và `email` trong compact constructor của `CreateCustomerRequest` record trước khi `@NotBlank`/`@Size` chạy, dùng `@Pattern` cho `phone` và `memberLevel`, và bổ sung handler cho `MethodArgumentNotValidException`, `HttpMessageNotReadableException`, `MethodArgumentTypeMismatchException`, `DataIntegrityViolationException` trong `GlobalExceptionHandler` | **Giữ** toàn bộ và **sửa** bỏ `@Positive` trên `customerId`/`showtimeId` của `CreateBookingRequest` (chỉ giữ `@NotNull`) để ID không tồn tại (như `0` hoặc `-1`) trả `404 NOT_FOUND` đúng theo bảng nghiệp vụ thay vì `400`. **Kiểm chứng:** qua `RoomAndCustomerApiTest` và `BookingApiTest`. |
| 3 | Kiểm tra các tệp SQL Pha 1 và hoàn thiện tính năng nâng cao 4.3.4 (`cancel`, `CHECK (available_seats >= 0)`) | Phát hiện lỗi cú pháp ở `i2_suat_buoi_toi.sql` (`vailable_seats`, hàm `time()` trên H2), `i3_ve_khach_gold.sql` (thiếu `JOIN movies m`), `f3_khach_mua_nhieu.sql` (nhầm alias `c2`/`n`), gợi ý thêm `CONSTRAINT ck_showtimes_available_seats CHECK (available_seats >= 0)` vào `schema.sql` và endpoint `POST /api/bookings/{id}/cancel` khoá `Booking` rồi `Showtime` | **Giữ** toàn bộ bản sửa SQL (dùng `CAST(s.start_time AS TIME)` chuẩn H2/MySQL) và logic `cancel` khoá theo thứ tự `Booking` -> `Showtime` để tránh double-cancel và deadlock. **Kiểm chứng:** viết `SqlVerificationTest` chạy trực tiếp cả 6 tệp SQL trên H2 `MODE=MySQL` và `BookingApiTest.huyVeConfirmed_traLaiGheVaChanHuyLanHai` + `coSoDuLieuTuChanSoGheAm`, tất cả đều xanh. |
