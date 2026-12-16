# Kết quả demo pha 2 (chạy thật)

Ngày chạy: 16/12/2026, trên máy dev. Hệ thống chạy đủ kiến trúc pha 2 bằng `docker-compose.scale.yml`: Nginx, 2 instance API, worker xuất file, PostgreSQL, Redis. Mọi request đi qua Nginx tại `localhost:8080`.

Kịch bản chi tiết từng thao tác nằm ở [demo.md, mục 8](demo.md#8-bản-demo-ngắn-khoảng-6-phút). Số đo trước/sau lấy từ các phiên Kaggle, xem [report.md](../../report.md).

Thứ tự bên dưới theo các mục của [report.md](../../report.md).

## B4. Tắt một instance API (report.md mục 5)

Tắt app-1 khi người dùng đang gọi liên tục: **27/27 request vẫn trả 200**. App-1 tắt êm trong dưới 1 giây. Request rơi đúng lúc app-1 đang tắt được Nginx gửi lại sang app-2.

![B4: tắt một instance](demo-anh/b4-tat-mot-instance.png)

## B8. Hai người sửa cùng một sơ đồ (report.md mục 6)

Hai người cùng gửi thao tác dựa trên version 2: **cả hai đều được nhận** (version 3, rồi version 4). Cách của pha 1, gửi lại cả sơ đồ với version 2, bị **409**.

![B8: hai người cùng sửa](demo-anh/b8-hai-nguoi-cung-sua.png)

## B5. Chống dò mật khẩu (report.md mục 7)

Sai mật khẩu 5 lần đều nhận **401**. Lần thứ 6 nhận **429** kèm `Retry-After: 180`, dù email này không tồn tại.

![B5: chống dò mật khẩu](demo-anh/b5-chong-do-mat-khau.png)

## B6. Xuất PNG qua hàng đợi (report.md mục 8)

- API trả **202** ngay khi nhận yêu cầu.
- Worker vẽ xong sau dưới 1 giây.
- Ảnh tải về là bản version 4: có cả thay đổi của hai người ở demo B8.

![B6: xuất file qua hàng đợi](demo-anh/b6-xuat-file-qua-hang-doi.png)

Ảnh gốc do worker xuất ra: [b6-anh-xuat-ra.png](demo-anh/b6-anh-xuat-ra.png).
