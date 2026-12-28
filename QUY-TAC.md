# Kiến trúc và quy tắc code

Ứng dụng nhỏ, nên chỉ có những quy tắc thật sự cần. Muốn đổi quy tắc thì sửa file này trước, rồi mới sửa code.

## Các phần

| Thư mục | Việc duy nhất của nó | Được gọi tới |
|---|---|---|
| `ui/` | Hiện màn hình, nhận thao tác bấm | `sync/`, `data/`, `background/` |
| `background/` | Giữ cho việc tải chạy nền, hiện thông báo | `sync/`, `data/` |
| `sync/` | Quy tắc tải lên và quy tắc được phép xóa | chỉ các interface của chính nó |
| `data/` | Nói chuyện với Immich, đọc ảnh trên máy, lưu cài đặt, ghi nhật ký | `sync/` (chỉ để dùng kiểu dữ liệu và interface) |

`sync/` không được import bất cứ thứ gì của Android. Nhờ vậy quy tắc xóa ảnh test được trên máy tính, không cần điện thoại.

## Quy tắc

1. **Ảnh chỉ được xóa sau khi server xác nhận.** Server phải báo đã lưu đúng mã SHA-1 của file, file không nằm trong thùng rác, và đã vào album. Quy tắc này nằm trong `sync/`, và được hỏi lại server ngay trước lúc xóa.
2. **Mỗi file code một việc.** Màn hình không tự gọi mạng hay tự quyết định xóa.
3. **Không giữ cả file trong RAM.** Luôn đọc và gửi từng mẩu.
4. **Lỗi nào cũng có mã.** Mã khai báo ở một chỗ (`sync/ErrorCode.kt`), không bỏ qua lỗi trong im lặng.
5. **Không ghi API key vào nhật ký.**
6. **Không thêm thư viện vào ứng dụng** nếu Android đã có sẵn thứ làm được việc đó.
7. **Sửa quy tắc tải hoặc xóa thì phải có test đi kèm.** Test dùng bản giả đơn giản (fake), và chạy được với server Immich thật.
8. **Tên trong code bằng tiếng Anh, chữ hiện cho người dùng bằng tiếng Việt.** Comment chỉ để giải thích lý do.

## Giữ ứng dụng nhẹ

9. **File APK bản phát hành không quá 300 KB.** Vượt mức thì phải tìm nguyên nhân trước khi phát hành.
10. **Luôn đóng gói bản phát hành với R8 và cắt tài nguyên thừa** (`isMinifyEnabled`, `isShrinkResources`).
11. **Hình vẽ dùng vector hoặc shape XML**, không thêm ảnh PNG. Phông chữ chỉ giữ ký tự Latin và tiếng Việt, tối đa 2 độ đậm.
12. **Tải tối đa 5 file cùng lúc** (`SyncEngine.PARALLEL`), chạy ở luồng ưu tiên thấp. Kiểm tra mã SHA-1 thì từng file một. Màn hình và thông báo cập nhật tối đa khoảng 1 đến 2 lần mỗi giây.

## Tái sử dụng code

13. **Việc dùng ở từ 2 màn hình trở lên thì đặt trong `ui/Screen.kt`** (thông báo, báo lỗi, chạy việc nền, chừa lề). Kiểu chữ, nút, ô nhập đặt trong `values.xml`.
14. **Phần quy tắc chỉ gọi interface trong `sync/Ports.kt`.** Muốn đổi server khác Immich thì chỉ viết thêm một lớp `PhotoServer`.
15. **Không tạo lớp trừu tượng khi mới có một chỗ dùng**, trừ các interface ở quy tắc 14.

## Review trước mỗi bản phát hành

- [ ] `./gradlew testDebugUnitTest lintRelease assembleRelease` không có lỗi
- [ ] `sync/` không import `android.*`; ứng dụng không có thư viện nào ngoài thư viện chuẩn Kotlin
- [ ] Test với server Immich thật đã chạy, gồm cả ngắt kết nối giữa file
- [ ] Không lỗi nào bị bỏ qua mà không ghi nhật ký
- [ ] Nhật ký gửi đi không có API key hay địa chỉ server
- [ ] Dung lượng APK trong giới hạn
- [ ] Đã xem ảnh chụp các màn hình trong `app/build/screens`
