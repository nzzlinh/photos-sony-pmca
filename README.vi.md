<div align="center">

# Photos

**Đưa ảnh từ máy ảnh Sony thẳng lên Google Photos.**<br>
Thiết lập một lần. Sau đó chỉ cần có Wi-Fi.

[**Tải ứng dụng**](https://github.com/nzzlinh/photos-sony-pmca/releases/latest) · [Cách cài](#cài-một-lần) · [Cách dùng](#dùng-hằng-ngày) · [English](README.md)

![Chọn ảnh ngay trên máy ảnh](docs/screenshots/cursor-selected.png)

</div>

## Vì sao bạn sẽ thích

- **Giữ nguyên ảnh gốc.** Ảnh JPEG và RAW đủ kích thước, không bị nén lại.
- **Một nút cho ảnh hôm nay.** App tự tìm ngày chụp gần nhất và tải lên ảnh nào chưa có.
- **Biết ảnh nào đã tải.** Ảnh đã tải lên được đánh dấu và ẩn đi để bạn khỏi gửi lại.
- **Tự làm tiếp.** Wi-Fi rớt giữa chừng thì app chờ, kết nối lại rồi gửi tiếp.
- **Hợp với nút máy ảnh.** Lướt hàng nghìn ảnh bằng hai bánh xe.
- **Riêng tư.** App chỉ có quyền *thêm* ảnh, không xem, sửa hay xóa được gì trong Google Photos của bạn.
- **Miễn phí, mã nguồn mở.**

| Tải ảnh hôm nay | Chọn ảnh | Theo dõi tiến độ |
|:---:|:---:|:---:|
| ![](docs/screenshots/menu.png) | ![](docs/screenshots/gallery.png) | ![](docs/screenshots/uploading.png) |

## Bạn cần có

- Máy ảnh Sony hỗ trợ *PlayMemories Camera Apps*. [Xem máy của bạn có hỗ trợ không](https://openmemories.readthedocs.io/devices.html):
  cột *App Support* phải có dấu ✔. Đã thử trên **a6000**; các
  máy khác có thể chạy được nhưng chưa ai thử.
- Mạng Wi-Fi và tài khoản Google.
- Máy tính Windows hoặc Mac và cáp USB, **chỉ dùng khi cài**.

## Cài một lần

1. Trên máy tính, tải **pmca-gui** từ [trang này](https://github.com/ma1co/Sony-PMCA-RE/releases/latest): file `.exe` cho Windows, `.dmg` cho Mac.
2. Tải **Photos.apk** từ [bản phát hành mới nhất](https://github.com/nzzlinh/photos-sony-pmca/releases/latest).
3. Bật máy ảnh rồi cắm cáp USB vào máy tính. Nếu máy ảnh hỏi, chọn *Mass Storage*.
4. Mở pmca-gui, vào thẻ **Install app**. Chọn **Select an apk**, bấm **Open apk...** rồi chọn file `Photos.apk`.
5. Bấm **Install selected app** và chờ đến khi báo hoàn tất. Đừng rút cáp trong lúc cài.

Trên máy ảnh, bấm **MENU**, mở **Application List** rồi chọn **Photos**.

> Sony không hỗ trợ cách cài này. Việc cài không thay firmware của máy, nhưng bạn tự chịu rủi ro. Nhớ sạc pin trước.

## Đăng nhập một lần

![Ba bước: quét mã trên máy ảnh, đăng nhập, chụp lại mã trên điện thoại](docs/images/sign-in.vi.svg)

Trước hết, kết nối Wi-Fi cho máy ảnh: **Settings → Wi-Fi network**. Sau đó chọn **Sign in with phone**.

1. Dùng điện thoại **quét mã** trên màn hình máy ảnh.
2. **Đăng nhập** Google trên điện thoại và cho phép. Điện thoại sẽ hiện một mã.
3. **Bấm OK** trên máy ảnh, đưa mã trên điện thoại vào khung rồi bấm nút chụp.

Mật khẩu Google của bạn không bao giờ đi qua máy ảnh.

## Dùng hằng ngày

1. Mở **Photos**, chọn **Start scanning**. Việc này mất vài giây.
2. Chọn **Upload photos** để tải ảnh của ngày gần nhất, hoặc **Choose photos** để tự chọn.
3. Chờ đến khi hiện **photos backed up**. Đừng thoát app trước lúc đó.

![Chức năng từng nút khi chọn ảnh](docs/images/controls.vi.svg)

Số cạnh chữ **C1: Upload** luôn cho biết bao nhiêu ảnh sẽ được gửi.

## Câu hỏi thường gặp

<details><summary><b>Nút C2 (thùng rác) có xóa ảnh không?</b></summary>

Không. Trong app này nút đó chỉ bỏ chọn ảnh. Ảnh chỉ bị xóa khỏi thẻ nếu bạn bật *Delete files after upload* trong phần
cài đặt; lúc đầu mục này tắt.
</details>
<details><summary><b>Google báo chưa xác minh ứng dụng này, có sao không?</b></summary>

Google hiện thông báo này với ứng dụng chưa được duyệt xong. App chỉ xin một quyền: thêm ảnh vào thư viện của bạn.
[Chính sách quyền riêng tư](https://nzzlinh.github.io/photos-login/privacy.html) (tiếng Anh) nói rõ dữ liệu được xử lý
thế nào. Chỉ tiếp tục nếu bạn thấy yên tâm.
</details>
<details><summary><b>Tải lên mất bao lâu?</b></summary>

Trên a6000 với Wi-Fi tốt, một ảnh RAW mất khoảng 12–15 giây, một ảnh JPEG khoảng 3 giây. Đặt máy gần router sẽ nhanh hơn.
</details>
<details><summary><b>Ảnh có tính vào dung lượng Google không?</b></summary>

Có. Ảnh được lưu ở chất lượng gốc nên tính vào dung lượng Google của bạn. Ảnh RAW khá nặng; bạn có thể bỏ qua chúng bằng
cách tắt **Settings → Include RAW**.
</details>
<details><summary><b>Máy ảnh không đọc được mã trên điện thoại.</b></summary>

Đặt chất lượng ảnh là JPEG hoặc RAW+JPEG, tăng độ sáng điện thoại, tránh bóng phản chiếu và để mã chiếm gần hết khung.
</details>
<details><summary><b>Tôi format thẻ nhớ xong phải đăng nhập lại.</b></summary>

Thông tin đăng nhập và danh sách ảnh đã tải nằm trên thẻ, nên format sẽ xóa cả hai. Bạn đăng nhập lại như trên.
</details>
<details><summary><b>Người nhặt được thẻ có dùng được tài khoản của tôi không?</b></summary>

Họ có thể thêm ảnh vào thư viện nhưng không xem được. Nếu mất thẻ, hãy gỡ quyền của app trong
[trang tài khoản Google](https://myaccount.google.com/connections).
</details>

Còn thắc mắc? [Hỏi tại đây](https://github.com/nzzlinh/photos-login/issues). Khi có lỗi, file `PRIVATE/STG/LOG.TXT` trên
thẻ giúp tìm nguyên nhân. Đừng gửi cho ai file `C.DAT` trong cùng thư mục, vì nó chứa thông tin đăng nhập của bạn.

## Dành cho lập trình viên

Xem phần [For developers](README.md#for-developers) và [Development](docs/DEVELOPMENT.md) (tiếng Anh).

## Ghi công

Dựa trên [STGUploader](https://github.com/Bostwickenator/STGUploader) của Alexander Gee, nhờ công cụ
[Sony-PMCA-RE và OpenMemories](https://github.com/ma1co/Sony-PMCA-RE) của ma1co. [Giấy phép MIT](LICENSE.txt).

Không liên kết với Sony hay Google.
