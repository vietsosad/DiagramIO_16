# DiagramIO

[![CI](https://github.com/vietsosad/DiagramIO_16/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/vietsosad/DiagramIO_16/actions/workflows/ci.yml)

DiagramIO là backend cho một web vẽ sơ đồ UML và ERD trực tuyến. REST API (JSON) phục vụ tài khoản, sơ đồ, lịch sử phiên bản, chia sẻ và xuất file. Các phiên theo dõi sơ đồ nhận thay đổi qua WebSocket STOMP. Đây là bài tập lớn môn Kiến trúc phần mềm, gồm hai pha:

- **Pha 1:** baseline, ưu tiên chạy đúng và đơn giản.
- **Pha 2:** cải tiến kiến trúc theo [kế hoạch pha 2](docs/ke-hoach-pha-2.md). Mỗi cải tiến xuất phát từ số đo của hệ thống hoặc từ đặc tả, được đo trước và sau trên cùng một cấu hình Kaggle CPU, và có một ADR ghi lại lý do ([docs/adr/](docs/adr/)).

> **Pha 2 đã hoàn tất:** tám cải tiến B1–B8, mười phiên đo trên Kaggle CPU, lượt đo tổng `final` so C0 (pha 1) với C-final (`v2.8.1`) trong cùng một phiên.
>
> Đọc nhanh: [Câu chuyện pha 2](#1-câu-chuyện-pha-2) · [Đáp ứng yêu cầu đề bài](#2-đáp-ứng-yêu-cầu-pha-2) · [Kết quả tổng](#6-kết-quả-tổng-c0--c-final) · [Các thí nghiệm](#7-các-thí-nghiệm-so-sánh) · [Báo cáo trình bày](report.md) · [Kết quả đo đầy đủ](docs/pha-2/ket-qua.md) · [Slide](docs/pha-2/output/bao-cao-pha-2-kaggle-final.pptx)

| Thành viên | Mã sinh viên | Phụ trách |
|---|---|---|
| Lê Hoàng Việt | 23020169 | Phép đo hiệu năng (M0), tối ưu truy cập dữ liệu (B1), cache hai tầng và HTTP conditional request (B2), cache xác thực link chia sẻ (B3), rà soát và gia cố, nhiều instance sau Nginx và tắt máy êm (B4), bảo vệ phần đăng nhập (B5), xuất sơ đồ qua hàng đợi và worker riêng (B6), CI, đóng gói |
| Hoàng Lê Minh | 23020112 | Lưu phiên bản theo nội dung (B7) |
| Nguyễn Văn Toán | 24020324 | Cộng tác theo thao tác (B8) |

Mã nguồn pha 1 (baseline) kế thừa từ repo gốc [Phamminh161005/DiagramIO](https://github.com/Phamminh161005/DiagramIO); repo này là bản fork, nơi thực hiện pha 2.

**Mục lục**

1. [Câu chuyện pha 2](#1-câu-chuyện-pha-2): từ "chạy đúng" tới "chạy tốt, có số đo chứng minh"
2. [Đáp ứng yêu cầu pha 2](#2-đáp-ứng-yêu-cầu-pha-2): bốn yêu cầu của đề bài và bằng chứng trong repo
3. [Bài toán và phạm vi](#3-bài-toán-và-phạm-vi)
4. [Hệ thống gồm những phần nào](#4-hệ-thống-gồm-những-phần-nào)
5. [Tám cải tiến: vấn đề, giải pháp, trước và sau](#5-tám-cải-tiến-vấn-đề-giải-pháp-trước-và-sau)
6. [Kết quả tổng C0 → C-final](#6-kết-quả-tổng-c0--c-final)
7. [Các thí nghiệm so sánh](#7-các-thí-nghiệm-so-sánh): phương pháp, kịch bản, cấu hình, mười phiên đo
8. [Đặc tả API](#8-đặc-tả-api)
9. [Cách chạy](#9-cách-chạy)
10. [Tài liệu liên quan](#10-tài-liệu-liên-quan)

## 1. Câu chuyện pha 2

Pha 1 kết thúc với một backend chạy đúng: đăng nhập JWT, quản lý sơ đồ, phân quyền chủ/edit/view, lịch sử và khôi phục phiên bản, chống ghi đè bằng optimistic locking. Pha 2 đặt câu hỏi tiếp theo: **hệ thống này chậm ở đâu, gãy ở đâu, và kiến trúc nào sửa đúng chỗ đó?** Nhóm trả lời bằng một vòng lặp cố định cho mọi cải tiến:

```mermaid
flowchart LR
    A["Đo hiện trạng"] --> B["Tìm nút thắt<br/>có bằng chứng"]
    B --> C["Chọn chiến thuật<br/>kiến trúc, ghi ADR"]
    C --> D["Triển khai sau<br/>tag hoặc cờ cấu hình"]
    D --> E["Đo trước và sau<br/>trong cùng một phiên Kaggle"]
    E --> F["Giải thích bằng<br/>số liệu phía server"]
    F --> A
```

**Chương 1: số đo pha 1 không đo backend.** Pha 1 đo bằng Locust, chạy chung 4 vCPU với app và PostgreSQL, kịch bản 100% ghi trên CSDL gần rỗng. Ở 100 người dùng, RPS đứng yên khoảng 747 còn độ trễ tăng dần. Cùng chuỗi request ở 10 người dùng, Locust đẩy được 330 req/s, còn k6 đẩy được 1.503 req/s. Vậy số đo pha 1 chủ yếu cho thấy giới hạn của Locust. Việc đầu tiên của pha 2 là **M0: dựng lại phép đo** ([ADR-0001](docs/adr/0001-phuong-phap-do.md)). M0 dùng k6 trên Kaggle CPU, dữ liệu 50.000 sơ đồ, số liệu phía server và flame graph.

**Chương 2: M0 chỉ ra nút thắt thật** ([đánh giá hiện trạng](docs/pha-2/danh-gia-hien-trang.md)):
- W2 (85% đọc) bị PostgreSQL chặn. Khi bão hòa, PostgreSQL dùng 1,73 nhân CPU, app chỉ 1,25 nhân. Riêng câu đếm sơ đồ công khai quét tuần tự cả bảng và chiếm 46% thời gian CSDL, dù chỉ 5% request gọi tới.
- W3 (sơ đồ 0,5-1,5 MB) bị việc chở `data` chặn: 83% CPU của app là Jackson chép chuỗi JSON từng ký tự.
- Test đếm SQL cho thấy sửa một sơ đồ chở `data` 3 lần, danh sách 20 sơ đồ chở 21 lần.

**Chương 3: tám bài toán, mỗi bài một chiến thuật.** Sáu bài toán đến từ số đo, hai đến từ đặc tả (xuất file, cộng tác). Mỗi bài toán chọn một chiến thuật kiến trúc riêng và ghi lý do vào một ADR ([mục 2.1](#21-đề-xuất-kiến-trúc-từ-đánh-giá-và-đặc-tả)). Kiến trúc đích vẫn là monolith ba tầng của pha 1, chạy nhiều bản sau Nginx, thêm Redis và một tiến trình worker. Nhóm không tách microservice ([mục 2.4](#24-kiến-trúc-phù-hợp-với-từng-bài-toán)).

**Chương 4: đo trước và sau trong cùng một phiên.** Mỗi cải tiến có một tag. Cấu hình trước và sau chạy xen kẽ trong cùng phiên Kaggle, trên cùng dữ liệu và cùng kịch bản. Các phép đo cũng tìm ra lỗi thật, và các lỗi đó được sửa rồi đo lại:
- cache trả bản cũ làm PUT nhận 409 sai (`b12`);
- Nginx làm PUT chậm thêm 40 ms (`b4`);
- sự kiện cộng tác đến sai thứ tự giữa các instance (`b8`).

**Chương 5: kết quả.** Bảng dưới gom các kết quả chính; mỗi hàng ghi phiên đo của nó. Các hàng thuộc những phép đo riêng, không phải một lần chạy duy nhất.

| Câu hỏi | Trước | Sau | Phiên |
|---|---|---|---|
| W2: sức chứa giữ p95 ≤ 100 ms | 200 req/s (C0) | 600 và 200 req/s qua 2 lần lặp, trung vị **400** (C-final) | `final` |
| W2 ở 400 req/s | C0 chỉ phục vụ 264 req/s, p95 5,6 s | **400 req/s, p95 25 ms**; SQL mỗi request 2,14 → 0,64 | `final` |
| W3: p95 lưu phiên bản sơ đồ lớn | 161,7 ms | **50,9 ms** | `final` |
| Bão đăng nhập 100 lần/s: p95 các API khác | 10,5 s, 0,5% lỗi | **31 ms**, không lỗi | `b5` |
| 30 yêu cầu xuất PNG lớn trong 10 s | 20/30 file, app hết heap, p95 API 238 ms | **30/30 file**, p95 API 18 ms | `b6` |
| 20 người cùng sửa một sơ đồ | 88,3% lần ghi bị 409, lan truyền p95 2,7 s | **0% 409**, lan truyền p95 68 ms (1 instance), 47 ms (3 instance) | `b8`, `final` |
| Một instance bị `kill -9` ở 400 req/s | Pha 1 chỉ có một tiến trình: ngừng dịch vụ | **1-2 POST lỗi** trên khoảng 48.000 request, ổn định lại sau 1-4 s | `final` |

Bốn mục tiêu chất lượng chưa đạt hoặc chỉ đạt một phần: mở rộng trên một máy (QA-S1), độ trễ trong bão đăng nhập (QA-R1), độ trễ trong đợt xuất (QA-P4) và dung lượng phiên bản (QA-ST1). Mỗi mục đều có nguyên nhân đo được ([mục 6.2](#62-bảng-thuộc-tính-chất-lượng)).

## 2. Đáp ứng yêu cầu pha 2

| # | Yêu cầu của đề bài | Cách nhóm đáp ứng | Bằng chứng |
|---|---|---|---|
| 1 | Dựa vào đánh giá hệ thống đã có hoặc đặc tả của bài toán để đề xuất các kiến trúc phù hợp | M0 đo hiện trạng trước mọi tối ưu. Sáu bài toán xuất phát từ số đo, hai từ đặc tả. Mỗi bài toán có một ADR ghi bối cảnh, phương án và lý do chọn | [Mục 2.1](#21-đề-xuất-kiến-trúc-từ-đánh-giá-và-đặc-tả), [đánh giá hiện trạng](docs/pha-2/danh-gia-hien-trang.md), [kế hoạch](docs/ke-hoach-pha-2.md), [ADR](docs/adr/) |
| 2 | Cần có đánh giá trước và sau khi cải tiến, chỉ rõ lý do tại sao có các cải tiến trên | Mỗi cải tiến có cấu hình trước và sau chạy xen kẽ trong cùng phiên. Kết quả được giải thích bằng số liệu phía server: số SQL, khối CSDL, tỉ lệ trúng cache, CPU từng tiến trình, flame graph | [Mục 2.2](#22-đánh-giá-trước-và-sau-chỉ-rõ-lý-do), [mục 5](#5-tám-cải-tiến-vấn-đề-giải-pháp-trước-và-sau), [kết quả đo](docs/pha-2/ket-qua.md) |
| 3 | Cần đánh giá duy nhất trên một cấu hình phần cứng, để cố định, nhóm nên sử dụng CPU trên Kaggle | Mọi số chính thức đo trên Kaggle Notebook CPU, cùng bố trí CPU, cùng dữ liệu, cùng bộ đo. Số đo trên máy dev chỉ dùng để chẩn đoán | [Mục 2.3](#23-một-cấu-hình-phần-cứng-kaggle-cpu), `env.txt` của từng [phiên đo](bench/results/) |
| 4 | Triển khai các kiến trúc phù hợp với từng bài toán | Tám chiến thuật khác nhau, đã cài đặt và có test. Bài toán nào cũng ghi phương án đã cân nhắc nhưng không chọn | [Mục 2.4](#24-kiến-trúc-phù-hợp-với-từng-bài-toán), [mục 4](#4-hệ-thống-gồm-những-phần-nào), mã nguồn và test |

### 2.1 Đề xuất kiến trúc từ đánh giá và đặc tả

| Bài toán | Nguồn | Bằng chứng | Kiến trúc đề xuất | ADR |
|---|---|---|---|---|
| [B1](#b1-truy-cập-dữ-liệu-chỉ-đọc-và-ghi-đúng-phần-cần) | Đánh giá | Đếm sơ đồ công khai chiếm 46% thời gian CSDL. Danh sách 20 sơ đồ chở `data` 21 lần (1,16 MB), sửa sơ đồ chở 3 lần. Ở W3, 83% CPU của app là chép chuỗi JSON | Projection (CQRS-lite), UPDATE có điều kiện, chép dữ liệu ngay trong CSDL, index, ghi `data` vào response bằng byte | [0002](docs/adr/0002-toi-uu-truy-cap-du-lieu.md) |
| [B2](#b2-cache-hai-tầng-và-etag) | Đánh giá | Đọc sơ đồ theo id là câu gọi nhiều nhất. Ở W3 nó chiếm 57% thời gian CSDL (92 ms mỗi lần) | Cache hai tầng (Caffeine, Redis) ghi sau commit và so version, HTTP conditional request (ETag/304) | [0003](docs/adr/0003-cache-hai-tang-etag.md) |
| [B3](#b3-cache-xác-thực-link-chia-sẻ) | Đánh giá + đặc tả | Mọi request có `X-Share-Token` thêm một SELECT. Đặc tả yêu cầu thu hồi link có hiệu lực ngay | Cache token dùng chung trên Redis (khóa SHA-256), đánh dấu trước khi đổi, xóa sau commit | [0004](docs/adr/0004-cache-token-chia-se.md) |
| [B4](#b4-nhiều-instance-sau-nginx) | Đánh giá | Một tiến trình duy nhất: chết là ngừng dịch vụ. Compose đặt `container_name` nên không chạy được nhiều bản | Nhân bản không trạng thái sau Nginx, readiness và liveness, tắt êm, khởi động lại cuốn chiếu | [0006](docs/adr/0006-mo-rong-ngang-san-sang.md) |
| [B5](#b5-bảo-vệ-phần-đăng-nhập) | Đánh giá | BCrypt tốn khoảng 50-100 ms CPU mỗi lần, chạy không giới hạn số lượng, không có rate limit | Rate limiting (token bucket theo địa chỉ và theo email), bulkhead cho phép băm, họ refresh token | [0007](docs/adr/0007-bao-ve-dang-nhap.md) |
| [B6](#b6-xuất-sơ-đồ-qua-hàng-đợi) | Đặc tả | Xuất PNG, SVG, PDF là chức năng của pha 2. Một lần vẽ sơ đồ lớn cần tới khoảng 85 MB heap | Queue-based load leveling, async request-reply (202), competing consumers, worker là tiến trình riêng | [0008](docs/adr/0008-xuat-so-do-bat-dong-bo.md) |
| [B7](#b7-lưu-phiên-bản-theo-nội-dung) | Đánh giá + đặc tả | Mỗi phiên bản là một bản sao đầy đủ của `data`, kể cả bản sao lưu tự tạo khi khôi phục | Lưu nội dung theo hash (content-addressed), khử trùng lặp trong từng sơ đồ | [0009](docs/adr/0009-luu-phien-ban-theo-noi-dung.md) |
| [B8](#b8-cộng-tác-theo-thao-tác) | Đặc tả | Optimistic lock trên cả sơ đồ: hai người sửa hai phần tử khác nhau thì người lưu sau vẫn nhận 409 | Sửa theo thao tác, server sắp thứ tự trong khóa dòng, sự kiện sau commit qua WebSocket STOMP và Redis pub/sub | [0010](docs/adr/0010-cong-tac-theo-thao-tac.md) |

Ngoài tám bài toán còn một đợt rà soát và gia cố sau B3: giới hạn kích thước body, app khởi động được khi Redis chết, bộ nhớ cache, CI, image ([ADR-0005](docs/adr/0005-ra-soat-gia-co-sau-b3.md)).

### 2.2 Đánh giá trước và sau, chỉ rõ lý do

- **Cùng một phép so.** Bản trước và bản sau là hai tag, hoặc cùng một jar với cờ bật/tắt (ví dụ `diagramio.cache.mode`, `diagramio.export.mode=sync`). Hai cấu hình chạy xen kẽ trong cùng phiên Kaggle, trên CSDL mẫu được chép lại trước mỗi lần chạy, với cùng kịch bản k6. Mỗi phép đo lặp 2 lần (M0: 3 lần). Báo cáo ghi trung vị, kèm khoảng min-max.
- **Lý do bằng số liệu phía server.** Mỗi kết quả đi kèm chỉ số giải thích nó: số câu SQL và khối CSDL mỗi request (`pg_stat_statements`), tỉ lệ trúng cache, CPU từng tiến trình, số request chờ pool, GC, flame graph (async-profiler). Ví dụ: sức chứa W2 tăng gấp 4 ở B1 vì CPU của PostgreSQL ở 200 req/s giảm từ 1,12 xuống 0,26 nhân.
- **Kiểm tra tính hợp lệ.** Báo cáo sinh tự động cảnh báo khi k6 bão hòa CPU, máy ảo bị chiếm CPU (steal), không đạt tốc độ yêu cầu, có 409 ngoài dự kiến hoặc có checkpoint giữa lần đo.
- **Chưa đạt thì ghi chưa đạt.** Mục tiêu nào chưa đạt đều có nguyên nhân đo được và hướng tiếp theo ([mục 6.2](#62-bảng-thuộc-tính-chất-lượng)).

Trước, sau và "vì sao" của từng cải tiến ở [mục 5](#5-tám-cải-tiến-vấn-đề-giải-pháp-trước-và-sau). Phép so tổng C0 → C-final ở [mục 6](#6-kết-quả-tổng-c0--c-final).

### 2.3 Một cấu hình phần cứng: Kaggle CPU

| Hạng mục | Cố định cho mọi phiên đo |
|---|---|
| Máy | Kaggle Notebook CPU: 4 vCPU (2 nhân vật lý × 2 luồng hyper-thread), RAM 31 GB, Ubuntu 24.04 |
| Phân CPU | `taskset`: CPU 0-2 cho hệ thống được đo (app, PostgreSQL, Redis, Nginx, worker), CPU 3 cho k6 và bộ thu số liệu |
| Phần mềm | JDK Temurin 21.0.13.1, PostgreSQL 16.16, Redis 7.4.12, k6 2.3.0. `bench/kaggle/setup.sh` cài từ máy trắng và kiểm tra SHA-256 |
| Dữ liệu | Seed 20261123, scale 1,0: 2.000 user, 50.000 sơ đồ (2% là sơ đồ 0,5-1,5 MB), 148.345 phiên bản, 20.000 link |
| Bằng chứng | Mỗi thư mục phiên trong [bench/results/](bench/results/) có `env.txt` (lscpu, phiên bản phần mềm), `configs.txt` (tag, commit, cờ), `manifest.json` |

Kaggle không cam kết cùng một CPU vật lý cho mọi phiên. Phiên M0 chạy trên AMD EPYC 7B12, chín phiên còn lại trên Intel Xeon 2,20 GHz. Tốc độ máy ảo cũng lệch: phiên `final` chậm hơn `b4`-`b5` khoảng một phần ba, tính theo CPU mà k6 tốn cho mỗi request. Vì vậy ADR-0001 đặt quy tắc: **chỉ so các cấu hình trong cùng một phiên**. Mốc C0 được đo lại trong `b12` và `final`, và mỗi phiên có cấu hình mốc riêng chạy xen kẽ ([bảng phiên đo](#74-mười-phiên-đo-trên-kaggle)).

### 2.4 Kiến trúc phù hợp với từng bài toán

Kiến trúc đích là **monolith ba tầng có module rõ ràng**, giữ quy tắc của pha 1, chạy nhiều bản sau Nginx. Redis lo cache, pub/sub và rate limit. PostgreSQL là nguồn sự thật và kiêm hàng đợi. Một tiến trình worker lo xuất file. Trong mỗi tầng, chiến thuật được chọn theo đặc điểm của bài toán:

| Bài toán | Đặc điểm quyết định | Chọn | Đã cân nhắc, không chọn |
|---|---|---|---|
| B1 | Nút thắt là việc thừa ở CSDL và dữ liệu chở qua lại | Làm ít việc hơn: projection, SQL viết tay, index | Bản sao chỉ đọc của PostgreSQL: cùng một máy thì không có thêm CPU hay đĩa |
| B2 | Đọc nhiều hơn ghi, sơ đồ "nóng" theo phân bố Zipf | Cache gần app, chỉ nhận version mới hơn | Cache TTL đơn giản: trả bản cũ, lần đọc chậm có thể đè bản mới |
| B3 | Thu hồi link phải có hiệu lực ngay trên mọi instance | Cache dùng chung, đánh dấu trước khi đổi; không ghi được dấu thì trả 503 | TTL ngắn: chỉ thu hẹp chứ không bỏ được cửa sổ dùng link đã thu hồi |
| B4 | Tiến trình là điểm lỗi duy nhất | Nhân bản không trạng thái, cân bằng tải, tắt êm | Kubernetes: ngoài phạm vi môn học, Kaggle không chạy container |
| B5 | Việc nặng CPU (BCrypt) tranh CPU với mọi API khác | Rate limit chặn trước khi băm, bulkhead cô lập phần CPU cho băm | Băm giả cho email chưa đăng ký: tốn đúng phần CPU mà kẻ tấn công nhắm tới |
| B6 | Việc dài, nặng, không cần trả kết quả ngay | Hàng đợi trên PostgreSQL (`FOR UPDATE SKIP LOCKED`), worker riêng | Kafka, RabbitMQ: quá nặng cho 4 vCPU |
| B7 | Nhiều phiên bản trùng nội dung (bản sao lưu khi khôi phục, lần lưu không đổi gì) | Lưu nội dung theo hash | Delta (JSON Patch): khôi phục phải cộng dồn nhiều patch. Sau B7, đây là hướng tiếp nếu cần giảm dung lượng hơn nữa |
| B8 | Sơ đồ là tập phần tử có id, thao tác trên các phần tử khác nhau giao hoán | Server sắp thứ tự thao tác trong khóa dòng, phát sự kiện sau commit | CRDT, OT: cần thư viện phía client và metadata lớn, không cần cho sửa trực tuyến |
| Toàn hệ thống | Một máy 4 vCPU, các module dùng chung bảng `diagrams` và luật quyền | Monolith nhiều bản sao, chỉ tách worker (hồ sơ tài nguyên khác hẳn) | Microservice: thêm lượt mạng, serialize và JVM mà không gỡ nút thắt nào đo được |

Chi tiết các phương án ở [kế hoạch mục 4.4](docs/ke-hoach-pha-2.md#44-phương-án-đã-cân-nhắc-nhưng-không-chọn) và mục "Các phương án" của từng ADR.

## 3. Bài toán và phạm vi

Sinh viên công nghệ thường xuyên vẽ sơ đồ UML và ERD khi làm đồ án. Mỗi bản vẽ có cấu trúc riêng, cần lưu lại lịch sử chỉnh sửa và chia sẻ cho người khác xem hoặc cùng sửa. Hệ thống có hai loại người dùng:

- **Khách (chưa đăng nhập):** xem sơ đồ công khai; xem hoặc sửa sơ đồ qua link chia sẻ, tùy quyền của link.
- **Người dùng đã đăng nhập:** tạo, sửa, xóa sơ đồ của mình; lưu và khôi phục phiên bản; tạo và quản lý link chia sẻ.

Bốn đối tượng chính là User (tài khoản), Diagram (tên, loại UML/ERD, dữ liệu JSON gồm `nodes` và `edges`, trạng thái công khai, chủ sở hữu, `version`), Diagram Version (bản chụp cố định của dữ liệu sơ đồ kèm ghi chú) và Diagram Share (link chia sẻ bằng token với quyền `view` hoặc `edit`).

Đã làm:

- **Pha 1:** đăng ký, đăng nhập bằng JWT; quản lý sơ đồ; lịch sử phiên bản và khôi phục; chia sẻ công khai và qua link; chống ghi đè bằng optimistic locking; tài liệu OpenAPI; đóng gói Docker.
- **Pha 2 (B1–B8):**
  - bộ đo hiệu năng tái lập được trên Kaggle;
  - truy cập dữ liệu chỉ đọc và ghi đúng phần cần thiết;
  - cache hai tầng (Caffeine, Redis) cho sơ đồ và phiên bản; ETag và 304;
  - cache xác thực link chia sẻ, thu hồi có hiệu lực ngay;
  - giới hạn kích thước request;
  - nhiều instance sau Nginx, probe liveness và readiness, tắt máy êm, khởi động lại cuốn chiếu không rơi request;
  - giới hạn tần suất đăng nhập (theo địa chỉ và theo email), trần số phép băm mật khẩu chạy cùng lúc, phát hiện refresh token bị dùng lại;
  - xuất sơ đồ ra PNG, SVG, PDF, JSON qua hàng đợi trên PostgreSQL, worker là tiến trình riêng;
  - nội dung phiên bản lưu một lần cho mỗi nội dung khác nhau của một sơ đồ;
  - cộng tác theo thao tác: sửa từng phần tử qua PATCH, thay đổi của người khác tới qua WebSocket STOMP, giữa các instance qua Redis;
  - CI.

Chưa làm hoặc ngoài phạm vi: giao diện frontend và canvas; CRDT, OT, danh tính khách và presence khi cộng tác; đăng nhập qua bên thứ ba; khôi phục mật khẩu qua email; mẫu sơ đồ.

## 4. Hệ thống gồm những phần nào

### 4.1 Toàn cảnh: pha 1 và pha 2

Pha 1 là một tiến trình Spring Boot gọi PostgreSQL. Pha 2 giữ nguyên ứng dụng đó và thêm các thành phần quanh nó:

```mermaid
flowchart LR
    subgraph Phase1["Pha 1"]
        direction LR
        C1["Client"] --> A1["Một tiến trình Spring Boot"]
        A1 --> P1[("PostgreSQL")]
    end
    subgraph Phase2["Pha 2: cấu hình nhiều instance"]
        direction LR
        C2["Client"] -->|"HTTP và WebSocket"| N["Nginx"]
        N --> A2["N instance API<br/>(cùng jar, Caffeine L1,<br/>broker STOMP riêng)"]
        A2 --> P2[("PostgreSQL<br/>sơ đồ, phiên bản, link,<br/>diagram_ops, export_jobs")]
        A2 <-->|"cache L2, token link,<br/>rate limit, pub/sub"| R[("Redis")]
        W["Worker xuất sơ đồ<br/>(cùng jar, profile worker)"] -->|"lấy job, lưu file"| P2
        P2 -->|"LISTEN/NOTIFY"| W
    end
```

| Thành phần | Vai trò | Thuộc bài toán |
|---|---|---|
| Nginx ([deploy/nginx/](deploy/nginx/)) | Chia tải `least_conn`. Instance chết thì chuyển GET, PUT, DELETE sang instance khác. Không gửi lại POST, PATCH để tránh tạo trùng. Chuyển tiếp WebSocket | B4 |
| API (N instance, cùng một jar) | Xác thực, phân quyền, nghiệp vụ. Mỗi instance có Caffeine L1 và broker STOMP riêng | B1–B8 |
| Redis | Cache L2 của sơ đồ, cache token link, bucket giới hạn tần suất, pub/sub cho cache và sự kiện cộng tác | B2, B3, B5, B8 |
| PostgreSQL | Nguồn sự thật. Kiêm hàng đợi `export_jobs`, nội dung phiên bản theo hash (`diagram_contents`), nhật ký thao tác `diagram_ops` | B1, B6, B7, B8 |
| Worker | Tiến trình riêng, không có web server. Lấy job bằng `FOR UPDATE SKIP LOCKED`, vẽ SVG, PNG, PDF, JSON | B6 |

**Đây không phải microservice.** Các API là bản sao của cùng một ứng dụng, dùng chung domain và CSDL; worker dùng cùng artifact với profile riêng. Sơ đồ C4 đầy đủ (context, container, component) ở [kiến trúc pha 2](docs/pha-2/kien-truc.md).

### 4.2 Ba tầng bên trong ứng dụng

Ứng dụng chia thành ba tầng. Phụ thuộc chỉ đi theo một chiều: tầng API và tầng truy cập dữ liệu đều phụ thuộc vào tầng nghiệp vụ, còn tầng nghiệp vụ không phụ thuộc vào ai.

| Tầng | Package | Vai trò | Được dùng |
|---|---|---|---|
| API | `api` | Controller, DTO, kiểm tra đầu vào, giới hạn kích thước body, header của proxy tin cậy, ETag/304, `GlobalExceptionHandler` đổi ngoại lệ nghiệp vụ thành mã HTTP | Spring Web |
| Nghiệp vụ | `domain` | Model, service, interface repository (port), ngoại lệ nghiệp vụ, luật phân quyền, cổng giới hạn tần suất | Chỉ Java thuần |
| Truy cập dữ liệu | `infrastructure` | Adapter SQL và JPA cài đặt port của domain, decorator cache, token bucket (Caffeine, Redis), BCrypt có bulkhead, JWT, filter xác thực và giới hạn tần suất | Spring Data JPA, JDBC, Caffeine, Spring Data Redis, Spring Security |
| Lắp ghép | `config` | Tạo service của domain bằng `@Bean`, chọn chế độ cache, cấu hình bảo mật, web và OpenAPI | Spring |

Tầng nghiệp vụ không import Spring, JPA, Servlet hay thư viện cache (không có `@Service`, `@Entity`, `@Transactional`). Quy tắc này được `ArchitectureTest` (ArchUnit) kiểm tra mỗi lần chạy test. Nhờ vậy các cải tiến của pha 2 nằm ở decorator và adapter quanh port của domain: cache bọc `DiagramRepository`, bulkhead bọc `PasswordHasher`, giới hạn tần suất là port `RateLimiter`, mà không phải sửa luật nghiệp vụ.

### 4.3 Đường đi của một request

```mermaid
flowchart LR
    C([Client]) --> F0["Header của proxy tin cậy"]
    F0 --> F1["Giới hạn body 4 MB (413)"]
    F1 --> RL["Giới hạn tần suất đăng nhập (429)"]
    RL --> F2["Filter JWT"]
    F2 --> F3["Filter X-Share-Token"]
    F3 --> CT["Controller: DTO, ETag/304"]
    CT --> S["Service + DiagramAccess (Java thuần)"]
    F3 -->|tra token| S
    S --> D["Decorator cache"]
    D --> L1[("Caffeine (L1)")]
    D --> L2[("Redis (L2, token)")]
    D --> A["Adapter SQL / JPA"]
    A --> PG[("PostgreSQL")]
```

### 4.4 Cấu trúc mã

Trong mỗi tầng, code được chia theo tính năng:

```
src/main/java/com/diagramio/
├── api/             auth, user, diagram, version, share, export, collab (mỗi phần có controller và dto/), dto/ dùng chung,
│                    RequestSizeLimitFilter, TrustedProxyHeaderFilter, ConditionalRequests (ETag), RawJsonSerializer
├── domain/          auth, user, diagram, version, share, access (Caller, DiagramAccess, Permission), ratelimit,
│                    export (ExportService phía API, ExportProcessor phía worker), collab (thao tác, DiagramEditor,
│                    sự kiện), exception
├── infrastructure/  auth, user, share (entity JPA, adapter), diagram, version (adapter SQL),
│                    cache (decorator, Caffeine, Redis, bộ theo dõi Redis), ratelimit (token bucket trong JVM, trên
│                    Redis), security (JWT, filter, BCrypt có bulkhead, interceptor STOMP, phiên WebSocket),
│                    export (hàng đợi bằng SQL, vẽ SVG, PNG, PDF, worker), collab (nhật ký thao tác, sự kiện qua Redis)
└── config/          AuthConfig, DiagramConfig, DiagramVersionConfig, ShareConfig, CacheConfig, CacheProperties,
                     RateLimitConfig, ExportConfig, ExportProperties, CollaborationConfig, CollaborationProperties,
                     WebSocketConfig, SecurityConfig, WebConfig, OpenApiConfig, ShutdownConfig
src/main/resources/db/migration/   V1__create_tables.sql, V2__seed_sample_user.sql, V3__create_refresh_tokens.sql,
                                   V4__phase2_indexes.sql, V5__refresh_token_family.sql, V6__export_jobs.sql,
                                   V7__version_contents.sql, V8__diagram_content_hash_not_null.sql, V9__diagram_ops.sql
bench/                             bộ đo: kịch bản k6, sinh dữ liệu, script Kaggle, báo cáo, kết quả các phiên (results/)
deploy/                            cấu hình Nginx dùng chung, script khởi động lại cuốn chiếu
```

### 4.5 Các điểm thiết kế chính

- **Xác thực ở filter, không lặp lại ở endpoint.** Filter JWT đọc `Authorization: Bearer <token>`, filter thứ hai đọc `X-Share-Token` của link chia sẻ. Hai filter không tự chặn request; việc trả 401 do `SecurityConfig` quyết định. Controller nhận sẵn tham số `Caller` (khách nếu không đăng nhập, không có link) hoặc `@CurrentUser UUID` (endpoint cần tài khoản).
- **Phân quyền ở một chỗ.** Luật quyền nằm trong `Caller`. Service chỉ gọi `DiagramAccess` với mức quyền cần (`VIEW`, `VIEW_HISTORY`, `EDIT`, `MANAGE`), nên mọi module trả cùng mã lỗi 404/401/403. `require` chỉ đọc chủ, cờ công khai và version (không đọc `data`). `requireLocked` thêm khóa dòng cho lưu và khôi phục phiên bản. `requireDiagram` đọc cả sơ đồ khi response trả nội dung.
- **Transaction theo quy tắc, không đặt khắp nơi.** Domain nhận transaction qua port `TransactionRunner` (infrastructure cài bằng `TransactionTemplate`). Transaction chỉ dùng khi phải đọc rồi ghi hoặc ghi nhiều bảng: làm mới token, lưu và khôi phục phiên bản. Quy tắc ghi trong `AGENTS.md`.
- **Chống ghi đè** bằng optimistic locking: sửa sơ đồ là một câu `UPDATE ... WHERE version = :expected`, không khớp thì 409. Lưu và khôi phục phiên bản khóa dòng sơ đồ (`SELECT ... FOR UPDATE`) để các yêu cầu đồng thời xếp hàng.
- **Dữ liệu sơ đồ là kiểu `DiagramData`.** Khi tạo từ request, nó kiểm tra cấu trúc `nodes`/`edges` và giới hạn 2 MB. Loại sơ đồ là enum `DiagramType`. Body request lớn hơn 4 MB bị từ chối (413) trước khi được đọc ([ADR-0005](docs/adr/0005-ra-soat-gia-co-sau-b3.md)).
- **Schema do Flyway quản lý**, Hibernate chỉ kiểm tra schema khớp với entity (`ddl-auto: validate`). CSDL gồm tám bảng: `users`, `refresh_tokens`, `diagrams`, `diagram_versions`, `diagram_contents`, `diagram_shares`, `export_jobs`, `diagram_ops`.

Cơ chế riêng của từng cải tiến (cache, hàng đợi, cộng tác...) ở [mục 5](#5-tám-cải-tiến-vấn-đề-giải-pháp-trước-và-sau); các luồng chi tiết vẽ trong [luồng nghiệp vụ](docs/luong-nghiep-vu.md).

## 5. Tám cải tiến: vấn đề, giải pháp, trước và sau

Mỗi cải tiến dưới đây theo cùng một khung: vấn đề đo được, giải pháp, số đo trước và sau trong cùng một phiên, và vì sao số đo thay đổi. Số liệu đầy đủ (khoảng min-max, CPU từng tiến trình, câu SQL tốn thời gian nhất) ở [docs/pha-2/ket-qua.md](docs/pha-2/ket-qua.md).

### B1. Truy cập dữ liệu: chỉ đọc và ghi đúng phần cần

**Vấn đề.** Câu đếm sơ đồ công khai quét tuần tự chiếm 46% thời gian CSDL. Danh sách và lịch sử chở cả cột `data` (tới 2 MB mỗi sơ đồ) dù response không trả. Sửa sơ đồ chở `data` 3 lần, khôi phục 4 lần. Ở W3, 83% CPU của app là chép chuỗi `data` vào response từng ký tự.

**Giải pháp.** Repository của sơ đồ và phiên bản chuyển sang SQL viết tay (`NamedParameterJdbcTemplate`), các bảng khác giữ JPA:
- danh sách và lịch sử là projection không có `data`, lấy trang cùng tổng số trong một câu;
- index một phần cho sơ đồ công khai, index `(owner_id, updated_at)`, `pg_trgm` cho tìm theo tên;
- sửa là một câu `UPDATE ... WHERE version = :expected RETURNING`;
- snapshot và khôi phục chép `data` ngay trong CSDL (`INSERT ... SELECT`, `UPDATE ... FROM`);
- `data` được ghi vào response bằng byte.

**Trước → sau** (phiên `b12`, C0 → C1):

| Chỉ số | C0 | C1 (B1) |
|---|---:|---:|
| W2: sức chứa giữ p95 ≤ 100 ms | 200 req/s | **800 req/s** (gấp 4) |
| W2: p95 ở 200 req/s | 100,8 ms | **9,0 ms** |
| W2: CPU PostgreSQL ở 200 req/s | 1,12 nhân | **0,26 nhân** |
| W2: khối CSDL mỗi request | 839 | **101** |
| W1 (ghi nhiều, 50 VU): throughput | 832 req/s | **1.191 req/s** (+43%) |
| W3: tốc độ còn phục vụ kịp | 30 req/s | **70 req/s** |

![B1: sức chứa và p95](docs/images/presentation-b1.svg)

**Vì sao.** Nút thắt của C0 là CPU của PostgreSQL, và B1 bỏ đúng phần việc thừa ở đó: CPU PostgreSQL giảm 77% nên cùng 3 CPU phục vụ được gấp 4 tải. Giới hạn: số câu SQL mỗi request của W3 chỉ giảm 31% vì mỗi lần mở sơ đồ vẫn cần một câu đọc nội dung; bỏ lần đọc đó là việc của B2. Mã SQL viết tay gắn với PostgreSQL, và `SqlPerRequestE2eTest` giữ các con số này làm mốc.

[ADR-0002](docs/adr/0002-toi-uu-truy-cap-du-lieu.md) · [Kết quả B1](docs/pha-2/ket-qua.md#3-b1-c0--c1) · [Báo cáo phiên `b12`](bench/results/20261126-144513-b12/report.md)

### B2. Cache hai tầng và ETag

**Vấn đề.** Sau B1, đọc sơ đồ theo id (câu gọi nhiều nhất) vẫn chạm CSDL ở mọi request. Client mở lại sơ đồ chưa đổi vẫn nhận lại toàn bộ nội dung.

**Giải pháp.** Decorator bọc `DiagramRepository`: Caffeine trong JVM (L1), Redis dùng chung (L2).
- Ghi CSDL xong, sau commit mới ghi trạng thái mới vào cache, và cache chỉ nhận version mới hơn.
- Xóa thì để lại bia mộ; nhiều instance thì báo nhau qua Redis pub/sub.
- Redis lỗi thì đọc thẳng CSDL.
- `GET` sơ đồ trả `ETag`. Client gửi lại trong `If-None-Match` thì nhận 304, sau khi đã kiểm tra quyền.

**Trước → sau** (phiên `b12`, C1 → C2 cache trong JVM):

| Chỉ số | C1 | C2 (B2) |
|---|---:|---:|
| W2: SQL mỗi request | 1,49 | **0,87** (−42%), trúng L1 80% |
| CPU PostgreSQL, trạng thái gần ổn định | | **−18%** (W2), **−53%** (W3) |
| W3: tốc độ còn phục vụ kịp | 70 req/s | **110-130 req/s** |
| W3: p50 ở 20 req/s | 19,2 ms | **5,2 ms** |

**Vì sao.** Cache bỏ lần đọc nội dung mà B1 không bỏ được, nên lợi nhiều nhất ở sơ đồ lớn (W3). p95 của W2 gần như không đổi (9-14 ms): phần còn lại là danh sách, tìm kiếm, lịch sử và các lần ghi, không thuộc phạm vi cache. Phiên `b12` tìm ra hai lỗi của B2 khi Redis hết thời gian chờ: cache trả bản cũ, và PUT đúng version nhận 409. Cả hai đã sửa bằng mốc version ([ADR-0003](docs/adr/0003-cache-hai-tang-etag.md) mục 8). Phiên `b3` đo lại: không còn lần 409 nào trong 28 lần chạy, tỉ lệ 304 tăng từ 0,3% lên 2,5-3,0%. Đánh đổi: L2 trên một instance tốn thêm khoảng 15% CPU app và làm W1 chậm 18%. L2 chỉ đáng giá khi nhiều instance dùng chung (B4).

[ADR-0003](docs/adr/0003-cache-hai-tang-etag.md) · [Kết quả B2](docs/pha-2/ket-qua.md#4-b2-c1--c2-c3) · [Sự cố và cách sửa](docs/pha-2/ket-qua.md#6-sự-cố-phát-hiện-trong-phiên-đo-và-cách-đã-sửa)

### B3. Cache xác thực link chia sẻ

**Vấn đề.** Mọi request có `X-Share-Token` thêm một SELECT `diagram_shares`. Cache kết quả đó thì nhanh hơn, nhưng đặc tả yêu cầu thu hồi link có hiệu lực ngay, trên mọi instance.

**Giải pháp.** Kết quả tra token được cache trên Redis (dùng chung), khóa là SHA-256 của token. Mọi thay đổi link đặt một dấu "đang đổi" trước khi ghi CSDL và xóa khóa sau commit. Không đặt được dấu (Redis lỗi) thì thao tác trả 503 thay vì có hiệu lực trễ.

**Trước → sau** (phiên `b3`, cùng jar `v2.3.2`, W2 400 req/s, cache token tắt → bật; cache sơ đồ `local` (C2) và `two-level` (C3)):

| Chỉ số | Cache token tắt (C2 / C3) | Bật (C2b3 / C3b3) |
|---|---:|---:|
| SQL mỗi request | 0,84 / 0,82 | **0,68 / 0,66** (−19% / −20%) |
| Transaction mỗi request | 0,75 / 0,73 | **0,59 / 0,57** (−21% / −22%) |
| Tỉ lệ trúng cache token | – | 80% |
| p50 mở link, cache `local`, lần lặp không bị nhiễu | 2,0 ms | **1,1 ms** |

**Vì sao.** Request qua link không còn chạm CSDL khi trúng cache. Sức chứa không đổi (700-750 req/s ở cả bốn cấu hình) vì máy tạo tải đã sát giới hạn. Ở lượt cuối, lần mở link trên W1 có p95 giảm từ 119,7 xuống 20,6 ms (C0 → C-final). Thu hồi có hiệu lực ngay được kiểm bằng `TwoInstanceCacheE2eTest` (QA-SEC1): hai instance thật, thu hồi ở A thì request đầu tiên ở B bị từ chối.

[ADR-0004](docs/adr/0004-cache-token-chia-se.md) · [Kết quả B3](docs/pha-2/ket-qua.md#73-cache-token-b3-c2--c2b3-c3--c3b3) · [Báo cáo phiên `b3`](bench/results/20261127-152353-b3/report.md)

### B4. Nhiều instance sau Nginx

**Vấn đề.** Pha 1 chạy một tiến trình duy nhất: tiến trình chết là ngừng dịch vụ, khởi động lại là gián đoạn.

**Giải pháp.** App không giữ trạng thái phiên, nên chạy được N bản sau Nginx (`least_conn`).
- Mỗi instance có probe liveness và readiness.
- Khi nhận SIGTERM, instance báo không sẵn sàng, đóng cổng, phục vụ nốt request đang chạy rồi mới tắt.
- `deploy/rolling-restart.sh` khởi động lại lần lượt từng instance và chờ JVM vừa khởi động ấm lên.
- Nginx không gửi lại POST, PATCH đã tới một instance, để tránh tạo trùng.

**Trước → sau** (phiên `b4` và lượt `final`; W7, W7r ở 400 req/s):

| Kịch bản | Kết quả |
|---|---|
| W7: một instance bị `kill -9` | `b4`: mất 1 request, ổn định lại sau 1 s. `final` (`v2.8.1`, 3 instance): 1 và 2 POST lỗi trên 48.205 và 47.947 request, ổn định lại sau 1 và 4 s (QA-A1 đạt) |
| W7r: khởi động lại cuốn chiếu | Không mất request nào ở cả `b4` lẫn `final` |
| Sức chứa W2, 1 / 2 / 3 instance trên cùng 3 CPU | 800 / 700 / 600-700 req/s (QA-S1 không đạt) |

**Vì sao.** Nhiều instance giữ được dịch vụ khi một tiến trình chết, nhưng trên một máy không thêm được CPU: mỗi JVM thêm JIT, GC và L1 riêng, nên sức chứa giảm đúng như kế hoạch dự báo. Phiên `b4` tìm ra ba chỗ phải sửa, đều đã sửa và kiểm lại:
- Nginx ghi body trên 16 KB ra file tạm, làm PUT chậm thêm 40 ms. Sau khi sửa (phiên `b5`), p99 sau Nginx giảm từ 54 xuống 35-44 ms.
- Khởi động lại cuốn chiếu không chờ JVM ấm, nên p99 lên tới 12 s. Giờ script chờ `SETTLE_SECONDS`.
- Heap chia nhỏ (682 MB mỗi instance) làm G1 phải Full GC. Giờ mỗi instance có heap 2 GB.

Ở lượt `final`, 3 instance trên 3 CPU đã bận 96-100% CPU ở 400 req/s, JIT không xong được, nên khởi động lại cuốn chiếu không mất request nhưng p99 lên vài giây ([ket-qua 13.3](docs/pha-2/ket-qua.md#133-sẵn-sàng-trên-3-instance-w7-w7r)).

[ADR-0006](docs/adr/0006-mo-rong-ngang-san-sang.md) · [Kết quả B4](docs/pha-2/ket-qua.md#8-b4-nhiều-instance-sau-nginx-phiên-b4) · [Báo cáo phiên `b4`](bench/results/20261128-050730-b4/report.md) · [Diễn biến W7 ở lượt cuối](bench/results/20261213-135759-final/charts/incident_Cf3h_w7_fixed400_r1.png)

### B5. Bảo vệ phần đăng nhập

**Vấn đề.** BCrypt cố ý tốn CPU. Đăng nhập không có giới hạn nào nên một cơn bão đăng nhập chiếm hết CPU của mọi API khác, và không có gì chống dò mật khẩu. Refresh token bị đánh cắp vẫn dùng được.

**Giải pháp.**
- Token bucket theo địa chỉ client (chặn trước khi tốn phép băm nào) và theo email cho các lần đăng nhập sai. Nhiều instance thì bucket nằm trên Redis.
- Bulkhead: số phép băm chạy cùng lúc có trần; chờ quá lâu thì trả 503 kèm `Retry-After`.
- Refresh token thuộc một họ theo phiên đăng nhập: gửi lại token đã dùng thì cả họ bị thu hồi.
- Tùy chọn trần CPU trung bình cho băm (`diagramio.auth.hashing.cpu-share`, tag `v2.9-b5r`, mặc định tắt, chưa đo trên Kaggle; ADR-0007 mục 3b).

**Trước → sau** (phiên `b5`, W2 400 req/s cộng 100 lần đăng nhập mỗi giây trong 60 giây):

| | Không có B5 | B5, bulkhead 1 (mặc định) | B5, bulkhead 2 |
|---|---|---|---|
| p95 các endpoint khác trước → trong bão | 15 ms → **10,5 giây** | 16 → **31 ms** | 14 → **45 ms** |
| Lỗi các endpoint khác trong bão | 0,5% | 0 | 0 |
| Lần sai được kiểm tra mỗi tài khoản bị dò | 26,8 | **5** | **5** |
| Đăng nhập thật thành công trong bão | 100%, p95 17,8 giây | 21% (còn lại 503 kèm `Retry-After`) | 35% |

![B5: p95 các API khác trong bão đăng nhập](docs/images/presentation-b5.svg)

**Vì sao.** Rate limit chặn 94% lượt dò từ ít địa chỉ trước khi băm, và bulkhead giữ phần CPU cho băm ở mức một nhân, nên các API khác còn CPU để chạy. Mức "p95 tăng không quá 20%" của QA-R1 chưa đạt: một trong ba CPU của máy đo vẫn dành cho băm, nên p95 tăng gấp đôi, dù vẫn dưới SLO 100 ms. Khi không có bão, B5 không tốn gì đo được.

[ADR-0007](docs/adr/0007-bao-ve-dang-nhap.md) · [Kết quả B5](docs/pha-2/ket-qua.md#9-b5-bảo-vệ-phần-đăng-nhập-phiên-b5) · [Báo cáo phiên `b5`](bench/results/20261201-131556-b5/report.md)

### B6. Xuất sơ đồ qua hàng đợi

**Vấn đề.** Xuất PNG, SVG, PDF là chức năng mới của pha 2. Vẽ ngay trong request thì mỗi lần vẽ sơ đồ lớn giữ một luồng Tomcat và tới khoảng 85 MB heap của API.

**Giải pháp.** `POST /diagrams/{id}/exports` tạo một job trong bảng `export_jobs` (chép nội dung sơ đồ ngay trong CSDL) và trả 202. Worker là tiến trình riêng, cùng jar, profile `worker`:
- lấy job bằng `FOR UPDATE SKIP LOCKED` kèm hạn giữ việc;
- vẽ ngoài transaction rồi lưu file;
- worker chết giữa chừng thì job hết hạn giữ việc và được worker khác lấy lại; kết quả chỉ được lưu khi số lần thử còn khớp (fencing), nên worker đã mất hạn không ghi đè được lần thử mới hơn;
- `LISTEN/NOTIFY` đánh thức worker, hỏi định kỳ là đường dự phòng.

**Trước → sau** (phiên `b6`, W2 400 req/s cộng 30 yêu cầu xuất PNG sơ đồ lớn trong 10 giây):

| | Vẽ trong request (trước B6) | Hàng đợi, 1 worker | Hàng đợi, 2 worker |
|---|---|---|---|
| p95 các endpoint khác trước → trong đợt xuất | 11 → **238 ms** | 11 → **18 ms** | 12 → 25 ms |
| Yêu cầu xuất có file | 20/30 (app hết heap, Nginx 504) | **30/30** | **30/30** |
| Tới khi có file p50 / p95 | 27,6 / 29,3 s (yêu cầu có file) | 18,7 / 28,0 s | 19,6 / 27,0 s |
| Job xong mỗi phút | – | 48 | 49 |

![B6: p95 các API khác và số file](docs/images/phase2-w6-export.svg)

**Vì sao.** Hàng đợi san tải: 30 yêu cầu đến trong 10 giây được một worker vẽ lần lượt, thay vì 30 lần vẽ cùng lúc trong heap của API. Giết worker giữa lúc vẽ (W6k) không mất job nào. Mức "p95 tăng không quá 20%" của QA-P4 chưa đạt: worker vẽ trên chính các CPU của API, và `nice` không tách được hai luồng hyper-thread của một nhân. Worker thứ hai trên cùng máy không xuất nhanh hơn mà làm API chậm thêm. Lượt đo lại `b6r` xuất đủ 30/30 file mỗi lượt; p95 các API khác tăng 94% với một worker `nice 10`, 29% với một worker SCHED_IDLE (đạt ngưỡng ở một trong hai lượt) và 84% với hai worker SCHED_IDLE. Khi chạy thật, worker cần CPU riêng.

[ADR-0008](docs/adr/0008-xuat-so-do-bat-dong-bo.md) · [Kết quả B6](docs/pha-2/ket-qua.md#10-b6-xuất-sơ-đồ-qua-hàng-đợi-phiên-b6) · [Đo lại `b6r`](docs/pha-2/ket-qua.md#107-đo-lại-với-sched_idle-ma-trận-b6r-tùy-chọn) · [Báo cáo phiên `b6`](bench/results/20261205-132054-b6/report.md)

### B7. Lưu phiên bản theo nội dung

**Vấn đề.** Mỗi phiên bản là một bản sao đầy đủ của `data`, kể cả bản sao lưu hệ thống tự tạo trước mỗi lần khôi phục và các lần lưu không đổi gì.

**Giải pháp.** Bảng `diagram_contents` lưu nội dung theo khóa `(diagram_id, SHA-256)`. Các phiên bản trùng nội dung trong một sơ đồ cùng trỏ đến một bản JSON. Snapshot là một câu SQL (chèn nội dung nếu chưa có, rồi chèn dòng phiên bản); `data` không đi qua app. Khử trùng lặp chỉ trong từng sơ đồ, để việc một hash đã tồn tại không tiết lộ nội dung của người khác. Migration V8 điền sẵn hash cho sơ đồ cũ.

**Trước → sau** (phiên `b7`; WH: 1.000 sơ đồ, mỗi sơ đồ 50 lần sửa khoảng 2% rồi lưu, kèm khôi phục):

| | Trước B7 | B7 (pglz) | B7 với LZ4 |
|---|---|---|---|
| Dung lượng phiên bản tăng thêm (WH) | 550,7 MB | **468,0 MB (−15,0%)** | 548,3 MB (−0,4%) |
| Nội dung lưu thêm cho 9.000 bản sao lưu khi khôi phục (WH) | 9.000 bản sao đầy đủ | **0** | **0** |
| p95 lưu phiên bản (W3) | 47,0 ms | 60,2 ms (+28%)¹ | 56,7 ms |
| p95 khôi phục / xem phiên bản (W3) | 73,0 / 39,4 ms | 71,9 / 38,7 ms | 77,2 / 40,9 ms |

¹ Trong phiên `b7`, snapshot phải tính hash cho sơ đồ cũ còn thiếu hash. V8 điền các hash đó một lần. W3 ở phiên `final` sau V8 ghi nhận p95 lưu phiên bản **50,9 ms**. Hai phép đo chạy ở hai phiên riêng, nên 50,9 ms chỉ cho thấy xu hướng sau sửa.

![B7: dung lượng phiên bản tăng thêm](docs/images/presentation-b7.svg)

**Vì sao.** B7 gộp đúng các bản trùng hệt: WH có 15,3% phiên bản trùng (9.000/59.000) và dung lượng giảm 15,0%. **QA-ST1 (giảm ít nhất 50%) chưa đạt**, vì mỗi lần lưu trong WH đều có sửa nên không trùng nhau. Giữ pglz mặc định vì LZ4 làm dung lượng WH tăng 17% so với pglz. Trên W1-W3, nơi có nhiều lần lưu lặp nội dung, mỗi phiên bản thêm vào nhỏ hơn C0 31-45%. Hướng tiếp nếu cần giảm hơn nữa là lưu delta hoặc theo từng phần tử.

[ADR-0009](docs/adr/0009-luu-phien-ban-theo-noi-dung.md) · [Kết quả B7](docs/pha-2/ket-qua.md#11-b7-lưu-phiên-bản-theo-nội-dung) · [Báo cáo phiên `b7`](bench/results/20261207-201055-b7/report.md)

### B8. Cộng tác theo thao tác

**Vấn đề.** Hai người cùng mở sơ đồ ở version 5. Người A sửa node X, người B di chuyển node Y; cả hai PUT cả sơ đồ. A thành công, B nhận 409 dù hai người sửa hai phần tử khác nhau. Mỗi lần sửa còn gửi lại cả sơ đồ, và không ai thấy thay đổi của người kia.

**Giải pháp.**
- `PATCH /diagrams/{id}/content` gửi một lô thao tác trên từng phần tử.
- Server khóa dòng sơ đồ, áp lô thao tác lên bản mới nhất bằng `DiagramEditor`, rồi ghi sơ đồ cùng nhật ký `diagram_ops` trong một transaction.
- Sau commit, sự kiện tới các phiên đang theo dõi qua WebSocket STOMP; giữa các instance thì qua Redis pub/sub.
- Client thấy hụt version thì bắt kịp bằng `GET /diagrams/{id}/ops?since=`.
- Từ `v2.8.1`, `EventSequencer` giữ sự kiện đến sớm tối đa 100 ms để giao đúng thứ tự version.

**Trước → sau** (W4: 20 người cùng sửa một sơ đồ khoảng 50 KB, mỗi người một node, khoảng 1 lần mỗi giây):

| | Đọc rồi PUT cả sơ đồ (C7, `b8`) | PATCH + STOMP, 1 instance (C8, `b8`) | PATCH + STOMP, 3 instance (Cf3h, `final`) |
|---|---:|---:|---:|
| Lần sửa xong mỗi giây | 7,2 | **19,9** | **19,9** |
| 409 trên lần ghi | 88,3% | **0%** | **0%** |
| Lan truyền p95 | 2.685 ms | **68 ms** | **47 ms** |
| Byte gửi mỗi lần sửa | 417 KB | **117 B** | 117 B |

![B8: 409 và lan truyền](docs/images/phase2-w4-collaboration.svg)

**Vì sao.** Thao tác trên các phần tử khác nhau giao hoán, nên server áp được thao tác dựa trên version cũ mà không cần bắt client đọc lại. Xung đột chỉ còn khi hai người sửa cùng một phần tử. QA-C1 đạt ở 20 người sửa, cả 1 và 3 instance. Ở 50 người sửa vẫn không có 409, nhưng lan truyền p95 lên 232 ms (`final`) và 538-579 ms (`b8`): mỗi lần sửa giữ khóa dòng khoảng 20 ms, nên một sơ đồ 50 KB nhận được khoảng 50 lần sửa mỗi giây, và thêm instance không nâng được trần đó. Phiên `b8` tìm ra khoảng 0,01% sự kiện tới sai thứ tự ở 3 instance; bản sửa `v2.8.1` được đo lại ở `final`, không còn version nào hụt hay sai thứ tự.

[ADR-0010](docs/adr/0010-cong-tac-theo-thao-tac.md) · [Kết quả B8](docs/pha-2/ket-qua.md#124-phiên-kaggle-b8) · [Đo lại sau bản sửa](docs/pha-2/ket-qua.md#134-w4-kiểm-tra-lại-thứ-tự-sự-kiện-trên-3-instance) · [Báo cáo phiên `b8`](bench/results/20261213-044756-b8/report.md)

## 6. Kết quả tổng C0 → C-final

### 6.1 So sánh trong cùng một phiên

Phiên `final` đo C0 (`v2.0-m0`, mã pha 1 cộng phần đo) và C-final (`v2.8.1`) xen kẽ trên cùng máy Kaggle và dữ liệu. Cả hai chạy một instance trong W1–W3. C-final chạy sau Nginx với cache hai tầng như khi triển khai nhiều instance, nên chi phí của hai thứ đó nằm trong số đo.

| Kịch bản / chỉ số | C0 | C-final |
|---|---:|---:|
| W1, 50 người dùng ảo: thông lượng | 909 req/s | 929 req/s |
| W2, sức chứa theo SLO (2 lần lặp) | 200, 200 req/s | **600**, 200 req/s (trung vị 400) |
| W2 ở 400 req/s: thông lượng, p95 | 264 req/s (quá tải), 5,6 s | **400 req/s, 25 ms** |
| W2 ở 400 req/s: SQL mỗi request | 2,14 | **0,64** |
| W2 ở 400 req/s: khối CSDL mỗi request | 864 | **113** |
| W3, p95 ở 20 req/s | 171,5 ms | **117,9 ms** |
| W3, p95 lưu phiên bản ở 20 req/s | 161,7 ms | **50,9 ms** |
| W3, tốc độ còn phục vụ kịp | 30 req/s | **50-90 req/s** |

![Toàn hệ thống ở 400 req/s](docs/images/presentation-final.svg)

![W2: p95 theo tốc độ yêu cầu, hai lần lặp](docs/images/phase2-w2-capacity.svg)

QA-P1 (sức chứa W2 gấp ít nhất 2 lần) đạt ở cả hai cách đọc.
- Lần lặp 2 khựng vài giây ở bậc 300 lúc Redis lỗi. Theo phương pháp, bậc lỗi đầu tiên chặn các bậc sau, nên lần đó chỉ tính 200, dù các bậc 400 và 500 sau đó vẫn đạt.
- Ở 400 req/s, C0 quá tải, nên p95 của nó là thời gian xếp hàng.
- W3 vẫn trên ngưỡng 100 ms ở 20 req/s vì riêng PUT sơ đồ 1 MB đã khoảng 180 ms.
- W1 (ghi nhiều) chỉ tăng 2%: cache hai tầng và Nginx trên cùng 3 CPU dùng hết phần B1 tiết kiệm ở CSDL.
- B1 riêng cho sức chứa gấp 4 ở phiên `b12`, còn tổng thể chỉ gấp 2-3: hai phiên khác máy ảo, và C-final có thêm Nginx, Redis.

[Phân tích lượt cuối và các giới hạn](docs/pha-2/ket-qua.md#13-lượt-đo-tổng-cuối-c0--c-final) · [Báo cáo Kaggle đầy đủ](bench/results/20261213-135759-final/report.md) · [Notebook Kaggle công khai và Output](https://www.kaggle.com/code/toannguyvn18/notebookb7/output) · [Slide tổng kết pha 2](docs/pha-2/output/bao-cao-pha-2-kaggle-final.pptx)

### 6.2 Bảng thuộc tính chất lượng

| QA | Mục tiêu | Kết quả | Đánh giá |
|---|---|---|---|
| QA-P1 | Sức chứa W2 (p95 ≤ 100 ms) ≥ 2 lần C0 | `final`: 200 → 600 và 200 req/s, trung vị 400. Riêng B1 (`b12`): 200 → 800 | **Đạt** |
| QA-P2 | W3: SQL mỗi request giảm ≥ 50%, p95 giảm | SQL 2,17 → 0,65 (−70%), p95 171,5 → 117,9 ms | **Đạt** |
| QA-P3 | Danh sách, tìm kiếm p95 ≤ 50 ms, không đọc `data` | Danh sách 17,7 ms, danh sách công khai 26,5 ms, tìm kiếm 38,7 ms | **Đạt** |
| QA-S1 | 1, 2, 3 instance: throughput không giảm | 800 → 700 → 600-700 req/s trên cùng 3 CPU | **Không đạt**, giải thích được |
| QA-A1 | Một instance chết: lỗi < 1%, hồi phục < 10 s | 1-2 POST lỗi trên khoảng 48.000 request, 1-4 s | **Đạt** |
| QA-R1 | Bão đăng nhập: p95 các API khác tăng ≤ 20%, chặn sau 5 lần sai | Đúng 5 lần sai mỗi tài khoản; p95 16 → 31 ms (+106%) thay vì 10,5 s | **Đạt một phần** |
| QA-P4 | Đợt xuất: p95 các API khác tăng ≤ 20%, 100% job xong | 30/30 file; p95 +64% (`b6`), +29% với SCHED_IDLE (`b6r`, đạt 1/2 lượt) | **Đạt một phần** |
| QA-ST1 | Dung lượng phiên bản WH giảm ≥ 50% | −15,0% | **Không đạt** |
| QA-C1 | 20 người cùng sửa: 409 gần 0, lan truyền p95 ≤ 200 ms | 0% 409, 47-68 ms ở 1 và 3 instance | **Đạt** (50 người: 232 ms) |
| QA-SEC1 | Thu hồi link ở instance A: request đầu tiên ở B bị từ chối | `TwoInstanceCacheE2eTest`, chạy ở mọi lần CI | **Đạt** |
| QA-M1 | Domain không import thư viện mới, `ArchitectureTest` xanh | Xanh ở mọi commit | **Đạt** |

Vì sao bốn mục chưa đạt đủ:
- **QA-S1:** máy đo có 3 CPU cho hệ thống. Thêm instance không thêm CPU mà thêm JIT, GC và L1 riêng của mỗi JVM. Cần mỗi instance có CPU riêng.
- **QA-R1:** một trong ba CPU vẫn dành cho băm mật khẩu, nên p95 gấp đôi thay vì sụp đổ. Trần CPU cho băm (`v2.9-b5r`) đã cài nhưng chưa đo trên Kaggle.
- **QA-P4:** worker vẽ trên chính các CPU của API. `nice` hay SCHED_IDLE không tách được hai luồng hyper-thread của một nhân. Cần cấp CPU riêng cho worker.
- **QA-ST1:** khử trùng lặp nguyên khối chỉ gộp bản trùng hệt. Bản sửa 2% vẫn là một bản mới.

Điều rút ra: trước khi thêm tài nguyên, bỏ việc thừa (B1 cho nhiều nhất); cache cần cơ chế nhất quán, không chỉ TTL; dự phòng không đồng nghĩa với tăng thông lượng; cô lập bộ nhớ không đồng nghĩa với cô lập CPU. Bảng QA gốc và chi tiết: [ket-qua mục 5](docs/pha-2/ket-qua.md#5-đánh-giá-theo-thuộc-tính-chất-lượng).

### 6.3 Kết quả không phụ thuộc phần cứng

`SqlPerRequestE2eTest` đếm câu SQL và số lần chở `data` của từng endpoint (sơ đồ 50 KB, cache tắt). Các con số này là của mã nguồn, không phụ thuộc máy; test giữ chúng làm mốc.

| Endpoint | Trước (C0): SQL / lần chở `data` | Sau |
|---|---|---|
| `PUT /diagrams/{id}` | 3 / 3 | 2 / 1 |
| `POST /diagrams/{id}/versions` | 4 / 2 | 2 / 1 |
| `POST .../versions/{vid}/restore` | 6 / 4 | 4 / 1 |
| `GET /diagrams`, tìm theo tên (trang 20 sơ đồ) | 4 / 21 | 1 / 0 |
| `GET /diagrams/{id}/versions` (10 phiên bản) | 2 / 11 | 2 / 0 |
| `POST`, `PATCH`, `DELETE` link chia sẻ | 4 / 3 / 4 câu | 2 / 2 / 2 câu |
| `GET /diagrams/{id}` kèm `X-Share-Token`, `GET /shares/{token}` | 2 câu | 0 câu khi trúng cache |
| `GET /diagrams/{id}` mở lại, sơ đồ chưa đổi | Gửi lại toàn bộ `data` | 304, không có body |
| `POST /diagrams/{id}/exports` (B6, chưa có trước đó) | | 3 câu (quyền, đếm job đang chờ, `INSERT ... SELECT`) / 0 |
| `PATCH /diagrams/{id}/content` (B8, chủ sửa một phần tử) | — | 4 / 2 |
| `GET /diagrams/{id}/ops?since=` (B8, bắt kịp hai lô) | — | 2 / 0 |

## 7. Các thí nghiệm so sánh

Toàn bộ dữ liệu đo nằm trong repo: kịch bản, cấu hình, số thô đã tóm tắt, báo cáo sinh tự động và biểu đồ của từng phiên. [Phương pháp đo (ADR-0001)](docs/adr/0001-phuong-phap-do.md) · [Hướng dẫn bộ đo](bench/README.md) · [Notebook chạy lại](bench/kaggle/diagramio-bench.ipynb) · [Notebook Kaggle công khai và Output](https://www.kaggle.com/code/toannguyvn18/notebookb7/output)

### 7.1 Phương pháp

- **Máy và dữ liệu:** như [mục 2.3](#23-một-cấu-hình-phần-cứng-kaggle-cpu). Mỗi lần chạy chép lại CSDL mẫu, nạp bộ đệm, checkpoint rồi mới đo.
- **Mô hình tải:** mô hình mở (tốc độ đến cố định) cho độ trễ, để hệ thống chậm không làm tải tự giảm theo. Mô hình đóng (số người dùng ảo cố định) cho W1, W4 và WH. Tìm sức chứa bằng cách tăng tốc độ theo bậc (W2: 100 req/s mỗi bậc 30 giây).
- **Sức chứa** là bậc cao nhất đạt liên tục từ bậc đầu với p95 ≤ 100 ms, lỗi < 1% và throughput ít nhất 95% tốc độ yêu cầu.
- **Lặp và thời lượng:** 2 lần lặp mỗi phép đo (M0: 3), các cấu hình chạy xen kẽ. Warm-up không tính vào số đo: 60 giây ở `m0`, `b12`, 180 giây từ `b3`. Từ `b4`, tốc độ tăng dần từ 50 req/s trong 90 giây đầu warm-up (`WARMUP_RAMP`), vì JVM nguội nhận ngay toàn bộ tải thì quá tải nhiều phút. Pha đo thường 180 giây.
- **Số liệu phía server:** CPU từng tiến trình và từng CPU, steal (`procstat.py`), Prometheus của app, `pg_stat_statements`, khối CSDL và TOAST, log Nginx, flame graph 60 giây trong một lần chạy riêng.
- **Kiểm tra tính hợp lệ** trong mỗi báo cáo: k6 không quá 0,8 CPU, steal, đạt tốc độ yêu cầu, không có 409 ngoài dự kiến, không có checkpoint giữa pha đo.

### 7.2 Kịch bản tải

| Mã | Nội dung | Dùng cho |
|---|---|---|
| W1 | Chuỗi 6 request của pha 1 (tạo, sửa, lưu phiên bản, khôi phục, tạo link, mở link), mô hình đóng, ghi nhiều | B1, B2, so với pha 1 |
| W2 | 85% đọc, 15% ghi; sơ đồ "nóng" theo phân bố Zipf; danh sách, tìm kiếm, lịch sử, mở qua link, ETag | B1–B4, nền của W5, W6, W7 |
| W3 | Như W2 trên sơ đồ lớn (0,5-1,5 MB) | B1, B2, B7 |
| W4 | 20 hoặc 50 người cùng sửa một sơ đồ khoảng 50 KB, mỗi người một node, khoảng 1 lần mỗi giây | B8 |
| W5 | W2 400 req/s cộng bão 100 lần đăng nhập mỗi giây trong 60 giây: dò bằng danh sách email lộ từ 4 địa chỉ (40%), dò 20 tài khoản từ 3.000 địa chỉ (30%), người dùng thật đăng nhập lại (30%) | B5 |
| W6, W6k | W2 400 req/s cộng 30 yêu cầu xuất PNG sơ đồ lớn trong 10 giây; W6k giết một worker giữa lúc vẽ | B6 |
| W7, W7r | W2 400 req/s qua 3 instance; W7 `kill -9` một instance, W7r khởi động lại cuốn chiếu | B4 |
| WH | 1.000 sơ đồ, mỗi sơ đồ 50 vòng sửa khoảng 2% rồi lưu phiên bản, khôi phục mỗi 5 vòng | B7 (QA-ST1) |

Chi tiết từng kịch bản và mức tải theo ma trận: [bench/README mục 3](bench/README.md#3-phép-đo).

### 7.3 Cấu hình và tag

Mỗi cấu hình là một tag. Các cấu hình chỉ khác nhau ở cờ thì dùng chung một tag.

| Cấu hình | Tag | Nội dung | Ma trận đo |
|---|---|---|---|
| C0 | `v2.0-m0` | Mã pha 1 cộng phần đo | `m0`, `b12`, `final` |
| C1 | `v2.1-b1` | C0 + B1 | `b12` |
| C2, C3 | `v2.2-b2` | C1 + B2, cache `local` (C2) hoặc `two-level` (C3) | `b12` |
| C2, C3 và C2b3, C3b3 | `v2.3.2` | Cùng một jar (B3, gia cố sau B3, bản sửa cache sau phiên `b12`), cache token tắt (C2, C3) hoặc bật (C2b3, C3b3) | `b3` |
| C3, C4x1, C4x2, C4x3 | `v2.4-b4` | B4: một app (C3) so với 1, 2, 3 instance sau Nginx, cùng tổng heap và tổng số kết nối CSDL | `b4` |
| C3, C4x1, C4x3, C4x3h | `v2.4.1` | B4 sau ba chỗ sửa của phiên `b4`. Không chạy riêng: các chỗ sửa được kiểm ở `b5` và `final` | `b4r` (không chạy) |
| C4x1, C5, C5n2 | `v2.5-b5` | B5: một instance sau Nginx, cờ B5 tắt (C4x1) so với giới hạn tần suất cộng bulkhead 1 (C5) hoặc 2 (C5n2) phép băm cùng lúc | `b5` |
| C6s, C6, C6w2 | `v2.6-b6` | B6: xuất đồng bộ trong request (C6s) so với hàng đợi và 1 (C6) hoặc 2 (C6w2) worker | `b6` |
| C6, C6i, C6w2i | `v2.6.1` | B6 đo lại: một worker `nice 10` (C6), một worker SCHED_IDLE (C6i), hai worker SCHED_IDLE (C6w2i) | `b6r` |
| C6, C7, C7z | `v2.6.1`, `v2.7-b7` | B7: mỗi phiên bản một bản sao `data` (C6) so với lưu theo nội dung, nén pglz (C7) hoặc LZ4 (C7z) | `b7` |
| C7, C8, C8x3 | `v2.7.1`, `v2.8-b8` | B8: đọc rồi PUT cả sơ đồ (C7) so với PATCH thao tác cộng WebSocket ở 1 (C8) hoặc 3 instance sau Nginx (C8x3) | `b8` |
| C0, Cf, Cf3h | `v2.0-m0`, `v2.8.1` | Lượt cuối: W1–W3 trên C0 và Cf (một instance). W4, W7, W7r trên Cf3h (ba instance, heap 2 GB mỗi instance) | `final` |
| C5, C5c20, C5c10, C5c05, Cf3h | `v2.9-b5r`, `v2.8.1` | Sau pha 2: trần CPU cho BCrypt ở 0 / 0,20 / 0,10 / 0,05 số CPU trên W5 (QA-R1); đo lại W7r ở 300 req/s trên Cf3h | `b5r` (tùy chọn, chưa chạy) |

### 7.4 Mười phiên đo trên Kaggle

Thời gian trong tên thư mục là UTC. Mỗi thư mục có `report.md` (sinh tự động), `summary.csv`, `charts/`, `configs.txt`, `env.txt`, `manifest.json`. Mỗi lần chạy có thư mục riêng (ví dụ `Cf_w2_fixed400_r1`: cấu hình, kịch bản, mức tải, lần lặp) gồm `k6-summary.json`, `meta.json`, `procstat.csv` và các bảng `pg_stat_*`; lần chạy flame graph (`_rprof`) có thêm `flame.html`.

| Phiên | Ngày | Câu hỏi | Cấu hình | Kịch bản | Lượt chạy | Kết luận chính |
|---|---|---|---|---|---|---|
| [`m0`](bench/results/20261124-061459-m0/report.md) | 24/11/2026 | Hiện trạng pha 1, nút thắt ở đâu? | C0 | W1, W2, W3 | 32 | W2 bị PostgreSQL chặn (đếm công khai 46% thời gian CSDL), W3 bị việc chở `data` chặn. Máy AMD EPYC 7B12 |
| [`b12`](bench/results/20261126-144513-b12/report.md) | 26/11/2026 | B1, B2 có tác dụng không? | C0, C1, C2, C3 | W1, W2, W3 | 56 | B1: sức chứa W2 200 → 800 req/s. B2: SQL −42%. Tìm ra 2 lỗi cache của B2 |
| [`b3`](bench/results/20261127-152353-b3/report.md) | 27/11/2026 | Bản sửa B2 đứng vững không? B3 bớt được gì? | C2, C2b3, C3, C3b3 | W2 | 28 | Không còn 409 sai. Cache token: SQL −20%, trúng 80% |
| [`b4`](bench/results/20261128-050730-b4/report.md) | 28/11/2026 | Nhiều instance có sẵn sàng và mở rộng được không? | C3, C4x1, C4x2, C4x3 | W2, W7, W7r | 28 | Sẵn sàng đạt, mở rộng trên một máy không. Tìm ra 3 chỗ phải sửa |
| [`b5`](bench/results/20261201-131556-b5/report.md) | 01/12/2026 | Bão đăng nhập còn làm sụp hệ thống không? | C4x1, C5, C5n2 | W2, W5 | 10 | p95 trong bão 10,5 s → 31 ms; 5 lần sai mỗi tài khoản |
| [`b6`](bench/results/20261205-132054-b6/report.md) | 05/12/2026 | Hàng đợi có giữ được API khi xuất file không? | C6s, C6, C6w2 | W6, W6k | 8 | 30/30 file, không mất job khi worker chết; p95 +64% |
| [`b7`](bench/results/20261207-201055-b7/report.md) | 07/12/2026 | Lưu theo nội dung tiết kiệm bao nhiêu? | C6, C7, C7z | W2, W3, WH | 16 | WH −15%; LZ4 tốn hơn pglz |
| [`b8`](bench/results/20261213-044756-b8/report.md) | 13/12/2026 | PATCH thao tác có bỏ được 409 không? | C7, C8, C8x3 | W2, W4 | 16 | 409 88,3% → 0%; tìm ra lỗi thứ tự sự kiện ở 3 instance |
| [`final`](bench/results/20261213-135759-final/report.md) | 13/12/2026 | Pha 2 tổng thể so với pha 1? | C0, Cf, Cf3h | W1, W2, W3, W4, W7, W7r | 34 | Kết quả tổng ở [mục 6](#6-kết-quả-tổng-c0--c-final); bản sửa thứ tự sự kiện đứng vững |
| [`b6r`](bench/results/20261214-124227-b6r/report.md) | 14/12/2026 | SCHED_IDLE có tách worker khỏi API không? | C6, C6i, C6w2i | W6 | 6 | Một worker SCHED_IDLE: p95 +29%, đạt ngưỡng 1/2 lượt |

Biểu đồ do các thành viên vẽ lại cho báo cáo trình bày nằm trong [docs/images/](docs/images/), sinh bằng [bench/analysis/phase2_charts.py](bench/analysis/phase2_charts.py) từ các phiên trên.

### 7.5 Chạy lại một phiên đo

Trên Kaggle: mở [notebook](bench/kaggle/diagramio-bench.ipynb) (Kaggle Notebook CPU, bật Internet), đặt `REF` (tag chứa ma trận, mặc định `v2.8-final`) và `MATRIX` (`final`, `b8`, `b7`, `b6r`, `b6`, `b5`, `b4`, `b3`, `b12`, `m0` hoặc `quick` để chạy thử), rồi chạy hết. Notebook cài phần mềm, sinh và nạp dữ liệu, build jar của từng cấu hình từ tag của nó, chạy ma trận và sinh báo cáo. Chạy thử trên máy trong container Ubuntu giống Kaggle: [bench/README mục 2](bench/README.md#2-chạy-thử-trên-máy-docker). Số đo trên máy dev chỉ dùng để chẩn đoán, không dùng để so sánh.

### 7.6 Số đo pha 1 (tham khảo)

Số đo pha 1 (Locust trên Kaggle, commit `ca41f27`) được giữ trong [docs/pha-1/kiem-thu-tai-locust.md](docs/pha-1/kiem-thu-tai-locust.md). Không so trực tiếp với pha 2: Locust, app và CSDL dùng chung CPU, kịch bản 100% ghi trên CSDL gần rỗng. Cùng chuỗi request ở 10 người dùng, Locust chỉ đẩy được 330 req/s còn k6 đẩy được 1.503 req/s, tức là số pha 1 chủ yếu đo giới hạn của công cụ tạo tải.

| Mức tải (pha 1) | Tổng RPS | p95 | p99 | Lỗi |
|---|---|---|---|---|
| 10 user | 329,78 | 7 ms | 9 ms | 0% |
| 50 user | 736,22 | 46 ms | 56 ms | 0% |
| 100 user | 747,49 | 110 ms | 130 ms | 0% |

## 8. Đặc tả API

Mọi endpoint có tiền tố `/api/v1`. Đặc tả đầy đủ (request, response, mã lỗi, header) nằm trong [docs/openapi.yaml](docs/openapi.yaml); khi app đang chạy có thể xem và gọi thử trên Swagger UI tại `http://localhost:8080/swagger-ui.html`. Các luồng xử lý phức tạp được vẽ trong [docs/luong-nghiep-vu.md](docs/luong-nghiep-vu.md).

| Nhóm | Method | Endpoint | Mô tả | Quyền |
|---|---|---|---|---|
| Xác thực | POST | `/auth/register` | Đăng ký tài khoản | Công khai |
| | POST | `/auth/login` | Đăng nhập, nhận access token và refresh token | Công khai |
| | POST | `/auth/refresh-token` | Đổi refresh token lấy cặp token mới | Công khai |
| | POST | `/auth/logout` | Đăng xuất: thu hồi refresh token của phiên đăng nhập này | Đăng nhập |
| | GET | `/users/me` | Thông tin cá nhân | Đăng nhập |
| | PATCH | `/users/me/password` | Đổi mật khẩu, cần mật khẩu cũ | Đăng nhập |
| Sơ đồ | GET | `/diagrams` | Sơ đồ của tôi: lọc theo loại, tìm theo tên, phân trang | Đăng nhập |
| | POST | `/diagrams` | Tạo sơ đồ mới | Đăng nhập |
| | GET | `/diagrams/public` | Danh sách sơ đồ công khai | Công khai |
| | GET | `/diagrams/{id}` | Chi tiết sơ đồ kèm dữ liệu; có `ETag`, nhận `If-None-Match` | Sơ đồ công khai, chủ, hoặc có link |
| | PUT | `/diagrams/{id}` | Cập nhật sơ đồ, kèm `version` | Chủ hoặc link edit |
| | DELETE | `/diagrams/{id}` | Xóa sơ đồ | Chủ |
| Cộng tác | PATCH | `/diagrams/{id}/content` | Áp một lô thao tác trên từng phần tử, kèm `baseVersion` | Chủ hoặc link edit |
| | GET | `/diagrams/{id}/ops?since=` | Các lô thao tác sau một version. Với 410, client tải lại sơ đồ | Chủ, người có link hoặc người đã đăng nhập xem sơ đồ công khai |
| | WebSocket | `/ws` (STOMP) | CONNECT kèm `Authorization: Bearer <token>` hoặc `X-Share-Token`, rồi SUBSCRIBE `/topic/diagrams/{id}` để nhận thay đổi | Như `GET .../ops` |
| Phiên bản | GET | `/diagrams/{id}/versions` | Danh sách phiên bản, mới nhất trước | Chủ hoặc có link |
| | POST | `/diagrams/{id}/versions` | Lưu phiên bản mới kèm ghi chú | Chủ hoặc link edit |
| | GET | `/diagrams/{id}/versions/{version_id}` | Chi tiết một phiên bản (bất biến, client được giữ mãi) | Chủ hoặc có link |
| | POST | `/diagrams/{id}/versions/{version_id}/restore` | Khôi phục về phiên bản đã chọn | Chủ hoặc link edit |
| Chia sẻ | GET | `/diagrams/{id}/shares` | Danh sách link chia sẻ | Chủ |
| | POST | `/diagrams/{id}/shares` | Tạo link quyền `view` hoặc `edit` | Chủ |
| | PATCH | `/diagrams/{id}/shares/{share_id}` | Đổi quyền của link | Chủ |
| | DELETE | `/diagrams/{id}/shares/{share_id}` | Thu hồi link | Chủ |
| | GET | `/shares/{token}` | Mở link chia sẻ: trả sơ đồ và quyền; có `ETag` | Công khai |
| Xuất | POST | `/diagrams/{id}/exports` | Yêu cầu xuất `svg`, `png`, `pdf` hoặc `json`: trả 202 và `Location` của job | Xem được sơ đồ, có tài khoản hoặc link |
| | GET | `/exports/{jobId}` | Trạng thái job (`queued`, `running`, `done`, `failed`), `downloadUrl` khi xong | Như trên, trên sơ đồ của job |
| | GET | `/exports/{jobId}/file` | Tải file đã xuất | Như trên |
| Hệ thống | GET | `/health` | Trạng thái dịch vụ và kết nối CSDL | Công khai |

Có hai cách xác thực. Người dùng đăng nhập gửi `Authorization: Bearer <accessToken>`. Người cầm link chia sẻ gửi `X-Share-Token: <shareToken>` khi gọi các endpoint `/diagrams/{id}...`, không cần đăng nhập. Gửi cả hai thì được gộp quyền.

Các quy tắc nghiệp vụ chính:

- Mật khẩu băm bằng BCrypt. Access token có hạn 15 phút. Refresh token có hạn 7 ngày, chỉ dùng được một lần và DB chỉ lưu bản băm. Sai email hay sai mật khẩu đều trả cùng một thông báo.
- Sơ đồ mới luôn ở chế độ riêng tư, dữ liệu khởi tạo là `{"nodes": [], "edges": []}`, loại chỉ nhận `UML` hoặc `ERD`.
- Khi cập nhật, client gửi `version` đang thấy. Lệch với CSDL thì trả 409 và dữ liệu giữ nguyên; khớp thì `version` tăng thêm 1. Trường `data` phải là object có mảng `nodes` và `edges`, tối đa 2 MB. Chỉ chủ được đổi `isPublic`.
- `GET /diagrams/{id}` trả `ETag: W/"<version>"` và `Cache-Control: no-cache, private`; gửi lại ETag đó trong `If-None-Match` thì nhận 304 không có body nếu chưa ai sửa. Người không có quyền vẫn nhận 401/403/404, không bao giờ nhận 304. `GET /shares/{token}` dùng ETag `W/"<version>-<role>"`.
- Phiên bản đã lưu không sửa được (`Cache-Control: private, max-age=31536000, immutable`). Khi khôi phục, hệ thống tự lưu một phiên bản sao lưu trạng thái hiện tại rồi mới chép dữ liệu cũ vào, cả hai bước trong một transaction.
- Danh sách sơ đồ luôn sắp "mới sửa trước" (`updatedAt` giảm dần, rồi theo `id`), nên thứ tự giữa các trang ổn định.
- Xuất sơ đồ là bất đồng bộ: `POST /diagrams/{id}/exports` trả 202 kèm `Location` và `Retry-After`; client hỏi `GET /exports/{jobId}` theo `Retry-After` tới khi `status` là `done` rồi tải `downloadUrl`. File đúng nội dung sơ đồ lúc yêu cầu (`renderedVersion`) và được giữ 24 giờ. Khách xem được sơ đồ công khai nhưng muốn xuất thì phải đăng nhập. Mỗi người có tối đa 5 job chưa xong. Bản đồng bộ `GET /diagrams/{id}/export?format=` chỉ có khi server chạy `diagramio.export.mode=sync` (để đo so sánh).
- Cộng tác: `PATCH /diagrams/{id}/content` nhận `baseVersion` (version client đang thấy) và 1 tới 1.000 thao tác, áp lần lượt lên bản mới nhất; `baseVersion` cũ hơn vẫn được áp, lớn hơn version hiện tại thì 409. Thao tác lên phần tử không còn chỉ bị từ chối riêng (trả trong `rejected`); xóa node thì xóa luôn các edge nối vào; `id` và đầu nối của edge không đổi được. Người theo dõi nhận sự kiện `ops`, `replaced` (PUT, khôi phục: tải lại) hoặc `deleted`; thấy hụt version thì gọi `ops?since=`, nhận 410 thì tải lại sơ đồ. Link bị thu hồi thì phiên WebSocket dùng link đó bị đóng ngay.
- Chỉ chủ quản lý được link chia sẻ. Link `view` cho xem sơ đồ và lịch sử; link `edit` cho sửa thêm sơ đồ, lưu và khôi phục phiên bản. Link bị thu hồi hoặc bị đổi quyền thì thay đổi có hiệu lực ngay từ request tiếp theo; mở lại link đã thu hồi nhận 404.

Mọi lỗi trả cùng một khung JSON:

```json
{ "timestamp": "2026-10-28T07:30:00Z", "status": 409, "error": "Conflict",
  "message": "Diagram version conflict: requested 1, current 2", "path": "/api/v1/diagrams/..." }
```

| Mã | Khi nào |
|---|---|
| 202 | Không phải lỗi: yêu cầu xuất đã vào hàng đợi |
| 304 | Không phải lỗi: sơ đồ chưa đổi so với `If-None-Match` (không có body) |
| 400 | Thiếu trường, sai định dạng, `title` dài hơn 255 ký tự, `data` sai cấu trúc hoặc quá 2 MB, `size` lớn hơn 100, mật khẩu cũ sai; lô thao tác sai cấu trúc; `since` lớn hơn version hiện tại |
| 401 | Chưa xác thực, token sai hoặc hết hạn, sai email hoặc mật khẩu; chỉ cầm `X-Share-Token` khi gọi endpoint cần tài khoản (`/users/me`, đăng xuất, sơ đồ của tôi, quản lý link); bị từ chối trên một sơ đồ khi không có tài khoản lẫn link của sơ đồ đó (ví dụ khách mở sơ đồ riêng tư) |
| 403 | Đã biết người gọi (có tài khoản, hoặc có link của chính sơ đồ đó) nhưng không đủ quyền với sơ đồ |
| 404 | Không tìm thấy sơ đồ, phiên bản, link, đường dẫn; token chia sẻ đã bị thu hồi |
| 405 | Sai method HTTP (header `Allow` liệt kê method hợp lệ) |
| 409 | Lệch `version` khi cập nhật hoặc lưu phiên bản; `baseVersion` của `PATCH .../content` lớn hơn version hiện tại; email hay username đã tồn tại; tải file xuất khi job chưa xong hoặc đã lỗi |
| 410 | `GET .../ops?since=` không bắt kịp được bằng nhật ký thao tác (PUT hoặc khôi phục ở giữa, lô cũ đã bị cắt, lịch sử quá 2 MB): client tải lại sơ đồ |
| 413 | Body request lớn hơn 4 MB (bị từ chối trước khi đọc) |
| 415 | Sai `Content-Type` (API nhận `application/json`) |
| 429 | Quá giới hạn tần suất đăng nhập, đăng ký, refresh token; quá 5 job xuất chưa xong; kèm `Retry-After` |
| 503 | `/health` khi mất kết nối CSDL; đổi quyền hoặc thu hồi link khi cache dùng chung (Redis) không phản hồi; quá nhiều phép băm mật khẩu chạy cùng lúc; kèm `Retry-After` |

## 9. Cách chạy

Chỉ cần Docker để chạy toàn bộ hệ thống. Muốn chạy app từ IDE hoặc chạy test thì cần thêm JDK 21.

Chạy toàn bộ bằng Docker:

```bash
cp .env.example .env            # đổi mật khẩu, JWT_SECRET, cổng nếu cần
docker compose up -d --build    # build image app, chạy PostgreSQL, Redis, app và worker xuất sơ đồ
```

App chạy ở `http://localhost:8080` (đổi bằng `APP_PORT`). Flyway tự tạo bảng và tài khoản mẫu `uet@gmail.com` / `uet123456` ở lần chạy đầu. Container app có healthcheck gọi `/api/v1/health`. Image chạy bằng user thường, tách lớp thư viện khỏi lớp mã (sửa code chỉ đổi lớp mã), và JVM tự đặt heap bằng 75% RAM của container.

CSDL dùng PostgreSQL 16 (cùng phiên bản với máy đo Kaggle). Volume tạo bởi bản 15 trước đây không mở được bằng bản 16: xóa volume dev bằng `docker compose down -v` (mất dữ liệu dev) hoặc `pg_dump` trước rồi nạp lại.

Chạy app từ IDE khi đang phát triển: chạy riêng CSDL bằng `docker compose up -d postgres`, rồi chạy `DiagramioApplication` (hoặc `./mvnw spring-boot:run`). App tự đọc file `.env`, nên `SPRING_DATASOURCE_URL` phải trỏ đúng cổng `POSTGRES_PORT`. Hai cách chạy dùng chung cổng 8080, không chạy cùng lúc. Chế độ cache mặc định (`local`) không cần Redis.

Đăng nhập, đăng ký, refresh token bị giới hạn tần suất (B5, [ADR-0007](docs/adr/0007-bao-ve-dang-nhap.md)): mặc định 20 lần mỗi phút mỗi địa chỉ cho đăng nhập và đăng ký cộng lại, 60 lần mỗi phút cho refresh token, và 5 lần đăng nhập sai liên tiếp mỗi email (sau đó một lần mỗi 3 phút). Vượt giới hạn trả 429; quá nhiều phép băm mật khẩu chạy cùng lúc (hoặc quá trần CPU dành cho băm, khi bật) trả 503; cả hai kèm `Retry-After`. Gửi lại một refresh token đã dùng kết thúc cả phiên đăng nhập đó (thu hồi mọi refresh token của phiên).

Xuất sơ đồ cần tiến trình worker (B6, [ADR-0008](docs/adr/0008-xuat-so-do-bat-dong-bo.md)): dịch vụ `worker` của `docker-compose.yml` dùng chung image với app, chạy profile `worker` (không có web server, không mở cổng). Chạy từ IDE thì mở thêm một tiến trình `java -jar target/diagramio-*.jar --spring.profiles.active=worker` (hoặc `./mvnw spring-boot:run -Dspring-boot.run.profiles=worker`) cùng CSDL. Không có worker thì job ở lại trạng thái `queued`. Nhiều worker (`docker compose up -d --scale worker=2`) cùng lấy việc mà không bao giờ trùng job.

Số liệu cho việc đo hiệu năng (Spring Boot Actuator) nằm trên cổng quản trị riêng, chỉ nghe `127.0.0.1`: `http://127.0.0.1:9090/actuator/prometheus` và `/actuator/health` (đổi cổng bằng `MANAGEMENT_PORT`). Cổng API không có endpoint Actuator nào; trong container, cổng quản trị không mở ra ngoài.

| Biến môi trường hoặc thuộc tính Spring | Ý nghĩa |
|---|---|
| `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB` | Tài khoản và tên CSDL; mật khẩu chỉ có tác dụng ở lần đầu tạo volume |
| `POSTGRES_PORT`, `APP_PORT` | Cổng mở ra máy cho CSDL và app |
| `SPRING_DATASOURCE_*` | Kết nối CSDL khi chạy app từ IDE |
| `JWT_SECRET` | Khóa ký JWT, ít nhất 32 ký tự; bắt buộc đổi khi triển khai thật |
| `DIAGRAMIO_CACHE_MODE` | Cache: `none`, `local` (mặc định, không cần Redis), `redis`, `two-level` (Caffeine + Redis, khi chạy nhiều bản) |
| `DIAGRAMIO_CACHE_SHARE_TOKENS` | `true` (mặc định) hoặc `false`: bật/tắt cache tra cứu token link chia sẻ |
| `REDIS_PORT` | Cổng mở ra máy cho Redis (chỉ dùng ở chế độ `redis`, `two-level`) |
| `DIAGRAMIO_HTTP_MAX_REQUEST_SIZE` | Body request lớn nhất (mặc định `4MB`); lớn hơn thì 413, không đọc |
| `DIAGRAMIO_HTTP_TRUSTEDPROXIES` | Proxy được tin `X-Forwarded-For` (địa chỉ hoặc CIDR, cách nhau bằng dấu phẩy; mặc định `127.0.0.0/8,::1`); header đó từ client khác bị bỏ. `docker-compose.scale.yml` thêm các dải địa chỉ của mạng Docker cho Nginx |
| `DIAGRAMIO_RATELIMIT_ENABLED` và `diagramio.rate-limit.*` | Giới hạn tần suất (mặc định bật): `credentials-per-ip`, `refresh-per-ip`, `login-failures-per-email`, mỗi giới hạn có `capacity` và `period` |
| `DIAGRAMIO_AUTH_HASHING_MAXCONCURRENT` | Số phép băm mật khẩu tối đa chạy cùng lúc mỗi instance (mặc định 0: một nửa số CPU, ít nhất 1); chờ quá `diagramio.auth.hashing.max-wait` (1 giây) thì 503 |
| `diagramio.export.*` | Xuất sơ đồ: `mode` (`async` mặc định, `sync` chỉ để đo), `max-pending-per-requester` (5), `max-attempts` (3), `lease` (60s), `retention` (24h), `max-image-side` (4096), `max-image-pixels` |
| `diagramio.collab.*` | `kept-batches` giữ 500 lô gần nhất mỗi sơ đồ, `reorder-wait` chờ version còn thiếu tối đa 100 ms, `max-subscriptions` giới hạn 16 sơ đồ mỗi kết nối |
| `WORKER_THREADS`, `WORKER_MEMORY` | Số luồng vẽ của mỗi worker (mặc định 1) và RAM của container worker (mặc định `1g`) |
| `JAVA_TOOL_OPTIONS` | Cờ JVM trong container; image đặt sẵn `-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError` |
| `SHUTDOWN_TIMEOUT` | Thời gian tối đa để phục vụ nốt request đang chạy khi app nhận SIGTERM (mặc định `20s`) |
| `APP_POOL_SIZE`, `APP_MEMORY` | Chỉ với `docker-compose.scale.yml`: số kết nối CSDL và RAM của mỗi instance (mặc định 4 và `2g`; dưới 1 GB heap thì GC quá tải khi có tải, ADR-0006) |

Chạy nhiều instance sau Nginx (B4, [ADR-0006](docs/adr/0006-mo-rong-ngang-san-sang.md)):

```bash
docker compose -f docker-compose.yml -f docker-compose.scale.yml up -d --build --scale app=3
bash deploy/rolling-restart.sh   # khởi động lại lần lượt từng instance
```

- Nginx nhận ở `APP_PORT` và chia tải cho các instance (`least_conn`); instance không mở cổng nào ra máy. Nhiều instance thì cache chạy chế độ `two-level` (file override đặt sẵn). Tổng số kết nối CSDL không tăng theo số instance: đặt `APP_POOL_SIZE` bằng tổng chia số instance.
- Mỗi instance có probe `liveness` và `readiness` (`/actuator/health/liveness`, `/actuator/health/readiness` trên cổng quản trị, chỉ trong container). Healthcheck của Docker dùng readiness, nên Nginx chỉ khởi động khi các instance đã sẵn sàng.
- Nhận SIGTERM, instance báo không sẵn sàng, thôi nhận kết nối mới, phục vụ nốt request đang chạy (tối đa `SHUTDOWN_TIMEOUT`) rồi mới tắt.
- `rolling-restart.sh`: với từng instance, Nginx thôi gửi tới nó, chờ request dở xong, Docker tắt êm rồi bật lại, chờ readiness, rồi Nginx gửi lại; chờ thêm `SETTLE_SECONDS` (mặc định 60) cho JVM vừa khởi động ấm lên rồi mới sang instance kế tiếp. Script chỉ khởi động lại container đang chạy; Docker Compose không có cập nhật cuốn chiếu sang image mới (ADR-0006).
- Một instance chết đột ngột: Nginx chuyển GET, PUT, DELETE sang instance khác; POST, PATCH đã gửi tới instance đó thì client nhận 502, không gửi lại để tránh tạo trùng.
- Client cộng tác nối WebSocket tại `/api/v1/ws` qua cùng cổng API. Khi một instance tắt có kế hoạch, phiên WebSocket nhận mã đóng 1001 và có thể nối lại qua Nginx rồi bắt kịp bằng `ops?since=`. [Luồng cộng tác](docs/luong-nghiep-vu.md#12-cộng-tác-theo-thao-tác)
- Giới hạn tần suất dùng chung cho cả cụm (bucket trên Redis, B5). Nginx ghi đè `X-Forwarded-For` bằng địa chỉ thật của client, nên client không tự đổi được địa chỉ của mình; đặt proxy khác phía trước thì proxy đó cũng phải ghi đè header này và khai báo trong `DIAGRAMIO_HTTP_TRUSTEDPROXIES`.

Thử nhanh bằng `curl`:

```bash
TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H "Content-Type: application/json" \
  -d '{"email":"uet@gmail.com","password":"uet123456"}' | jq -r .accessToken)
curl -s -X POST localhost:8080/api/v1/diagrams -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"title":"Shop ERD","diagramType":"ERD"}'
```

Kiểm thử:

- **CI** (GitHub Actions, `.github/workflows/ci.yml`) chạy ở mỗi pull request và mỗi lần đẩy lên `main`: toàn bộ test, `shellcheck` và kiểm tra cú pháp các script bộ đo và triển khai, kiểm tra `docker-compose.yml` và `docker-compose.scale.yml`, `nginx -t` cho cấu hình Nginx, build image.
- **Chạy test ở máy:** `./mvnw test` (cần Docker đang chạy). Có ba nhóm:
  - Unit test và test controller (MockMvc): chạy được ở mọi máy.
  - Test CSDL và Redis trong `infrastructure` (Testcontainers): không có Docker thì tự bỏ qua. Gồm cả các tình huống tranh chấp (lần đọc chậm không được đè bản mới, token đã thu hồi không được sống lại trong cache) và Redis bị treo giữa chừng (`docker pause`).
  - Test E2E hộp đen trong `src/test/java/com/diagramio/e2e`: khởi động cả app trên cổng ngẫu nhiên với PostgreSQL thật và chỉ gọi API qua HTTP, kiểm tra mọi endpoint với từng vai trò (chủ, link edit, link view, người khác, khách). Nhóm này cố ý báo lỗi khi không có Docker để không "xanh giả". Chạy riêng: `./mvnw test -Dtest='com.diagramio.e2e.**'`; bỏ qua: `./mvnw test -Dtest='!com.diagramio.e2e.**'`.
- Một số test E2E đáng chú ý, cũng là các bản demo kỹ thuật khi trình bày:
  - `SqlPerRequestE2eTest` đếm câu SQL, transaction và số lần chở `data` của từng endpoint (cache tắt), ghi bảng ra `target/bench/sql-per-request.md`; thay đổi làm đổi các con số này thì sửa con số trong test cùng PR.
  - `CacheE2eTest`, `ShareTokenCacheE2eTest`: ETag, 304, cache sơ đồ và cache token (đọc qua link khi trúng cache không tốn câu SQL nào).
  - `TwoInstanceCacheE2eTest`: hai bản app thật dùng chung PostgreSQL và Redis; sửa, xóa, thu hồi link ở bản này thì bản kia thấy.
  - `CollaborationOrderingE2eTest`: hai bản app thật, kết nối Redis của một bản bị làm chậm 20 ms; nhiều người PATCH xen kẽ trên hai bản, mọi phiên WebSocket nhận sự kiện đúng thứ tự version.
  - `RequestLimitsE2eTest`, `RedisDownAtStartupE2eTest`: giới hạn body (413) và app khởi động được khi Redis chưa lên.
  - `GracefulShutdownE2eTest`, `NginxFailoverE2eTest`: tắt êm (request đang chạy vẫn xong, readiness báo từ chối trước khi cổng đóng) và Nginx thật trước hai instance thật (Nginx thôi gửi tới một instance rồi instance đó tắt giữa lúc có tải mà không request nào lỗi; hết instance thì Nginx trả 502 theo khung JSON của API; client không tự đổi được địa chỉ của mình qua Nginx).
  - `RateLimitE2eTest`, `PasswordHashingBudgetE2eTest`: giới hạn theo địa chỉ (429 kèm `Retry-After`), lần đăng nhập sai thứ 6 với một email bị chặn từ địa chỉ nào cũng vậy, email chưa đăng ký bị đếm như nhau; trần CPU cho băm trả 503 ngay kèm `Retry-After`.
  - `CollaborationE2eTest`: PATCH, `ops?since` và WebSocket STOMP với từng vai trò, đóng phiên khi thu hồi link hay sơ đồ thôi công khai, và test hội tụ (nhiều người gửi thao tác ngẫu nhiên cùng lúc; trạng thái trong CSDL bằng kết quả phát lại sự kiện mọi người nhận và bằng kết quả phát lại nhật ký).
  - `ExportE2eTest`, `ExportSyncE2eTest`, `ExportWorkerProcessE2eTest`: xuất qua hàng đợi (mọi định dạng, file đúng nội dung lúc yêu cầu, quyền của từng vai trò, thu hồi link chặn job cũ), bản đồng bộ, và profile `worker` chạy như tiến trình riêng vẽ job do API tạo.
- Dùng JDK mới hơn 21 (ví dụ 25) thì thêm `-DargLine="-Dnet.bytebuddy.experimental=true"` để Mockito chạy được.

Việc thường làm khác:

- Xuất lại đặc tả API sau khi đổi endpoint (app đang chạy): `curl -o docs/openapi.yaml http://localhost:8080/v3/api-docs.yaml`. Khóa được sắp xếp cố định và server là URL tương đối, nên file chỉ thay đổi khi API thay đổi.
- Thay đổi CSDL: thêm file migration mới dạng `V<số>__mo_ta.sql` (hai dấu gạch dưới) trong `src/main/resources/db/migration`, không sửa các file đã có.
- Quy tắc kiến trúc, transaction, cache và kiểm thử cho người (và công cụ AI) sửa code: [AGENTS.md](AGENTS.md).

## 10. Tài liệu liên quan

Thứ tự đọc gợi ý khi chuẩn bị trình bày: README mục 1-2 (câu chuyện, yêu cầu) → [báo cáo trình bày](report.md) (từng cải tiến, sơ đồ, câu hỏi phản biện) → [kết quả đo](docs/pha-2/ket-qua.md) (số liệu đầy đủ) → ADR của phần cần trả lời sâu.

- [report.md](report.md): báo cáo trình bày pha 2, kèm thứ tự trình bày, demo kỹ thuật và câu hỏi phản biện. [Slide tổng kết](docs/pha-2/output/bao-cao-pha-2-kaggle-final.pptx).
- [docs/pha-2/ket-qua.md](docs/pha-2/ket-qua.md): kết quả đo của mọi phiên, bảng QA, sự cố phát hiện khi đo, giới hạn.
- [docs/pha-2/danh-gia-hien-trang.md](docs/pha-2/danh-gia-hien-trang.md): đánh giá hiện trạng và số đo C0 (M0).
- [docs/ke-hoach-pha-2.md](docs/ke-hoach-pha-2.md): kế hoạch pha 2, phương án đã cân nhắc, checklist.
- [docs/pha-2/kien-truc.md](docs/pha-2/kien-truc.md): sơ đồ C4 và cách triển khai đến `v2.8.1`.
- [docs/luong-nghiep-vu.md](docs/luong-nghiep-vu.md): các luồng xác thực, phân quyền, sơ đồ, phiên bản, chia sẻ, xuất file và cộng tác.
- [docs/viec-tiep-theo.md](docs/viec-tiep-theo.md): bàn giao pha 2, các mục tiêu còn giới hạn và hạng mục tùy chọn.
- [docs/adr/](docs/adr/): ADR-0001 (phương pháp đo), ADR-0002 (truy cập dữ liệu), ADR-0003 (cache hai tầng, ETag), ADR-0004 (cache token chia sẻ), ADR-0005 (rà soát và gia cố), ADR-0006 (nhiều instance, sẵn sàng), ADR-0007 (bảo vệ đăng nhập), ADR-0008 (xuất sơ đồ bất đồng bộ), ADR-0009 (lưu phiên bản theo nội dung), ADR-0010 (cộng tác theo thao tác).
- [bench/README.md](bench/README.md): cách chạy bộ đo trên Kaggle và trên máy; [bench/results/](bench/results/): kết quả mười phiên đo.
- [docs/openapi.yaml](docs/openapi.yaml): đặc tả API dạng OpenAPI 3.1. Xem trực quan bằng cách mở file trong [Swagger Editor](https://editor.swagger.io) (File, Import file) hoặc extension OpenAPI của VS Code.
- [docs/pha-1/kiem-thu-tai-locust.md](docs/pha-1/kiem-thu-tai-locust.md): số đo pha 1.
- [AGENTS.md](AGENTS.md): quy tắc kiến trúc, transaction, cache, bảo mật và kiểm thử của dự án.
