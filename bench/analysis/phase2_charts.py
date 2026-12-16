#!/usr/bin/env python3
"""Tạo biểu đồ SVG cho report.md từ kết quả Kaggle đã lưu, không cần cài thêm gói."""

from html import escape
from math import log10
from pathlib import Path
from statistics import median

from report import QA_C1_PROPAGATION_MS, Run, capacity_steps, read_csv

ROOT = Path(__file__).resolve().parents[2]
RESULTS = ROOT / "bench" / "results"
IMAGES = ROOT / "docs" / "images"
FINAL = "20261213-135759-final"
COLLAB = "20261213-044756-b8"
EXPORT = "20261205-132054-b6"
BEFORE = "#954b0e"
AFTER = "#165a92"
INK = "#172837"
GRID = "#d4dfe7"


def label(x, y, content, size=17, anchor="start", bold=False):
    weight = 700 if bold else 400
    return (
        f'<text x="{x:g}" y="{y:g}" font-size="{size}" text-anchor="{anchor}" '
        f'font-weight="{weight}">{escape(str(content))}</text>'
    )


def line(x1, y1, x2, y2, color=GRID, width=1, dash=""):
    return (
        f'<line x1="{x1:g}" y1="{y1:g}" x2="{x2:g}" y2="{y2:g}" '
        f'stroke="{color}" stroke-width="{width}" stroke-dasharray="{dash or "none"}"/>'
    )


def write_chart(name, height, title, subtitle, source, marks):
    svg = [
        f'<svg xmlns="http://www.w3.org/2000/svg" width="980" height="{height}" viewBox="0 0 980 {height}" role="img" '
        f'aria-labelledby="title source" font-family="system-ui,Segoe UI,sans-serif" fill="{INK}">',
        f'<title id="title">{escape(title)}</title>',
        f'<desc id="source">{escape(source)}</desc>',
        '<rect width="100%" height="100%" fill="#f8fbfd"/>',
        label(38, 44, title, 28, bold=True),
        label(38, 76, subtitle, 16),
        *marks,
        label(38, height - 24, source, 14),
        '</svg>',
    ]
    (IMAGES / name).write_text("\n".join(svg) + "\n", encoding="utf-8")


def capacity_chart():
    def x(rate):
        return 100 + (rate - 100) * 0.9

    def y(p95):
        return 371 - (log10(p95) - 1) * 111

    marks = [label(42, 105, "p95 (ms, thang log)", 16)]
    for value in (10, 20, 50, 100, 200, 500, 1000):
        threshold = value == 100
        marks.append(line(100, y(value), 910, y(value), INK if threshold else GRID, 1, "3 5" if threshold else ""))
        marks.append(label(86, y(value) + 5, value, 15, "end"))
    marks.append(label(912, y(100) - 7, "SLO", 14))
    for rate in range(100, 1001, 100):
        marks.append(label(x(rate), 397, rate, 15, "middle"))
    marks.append(label(505, 422, "Tốc độ yêu cầu (req/s)", 17, "middle"))

    for config, color, legend, legend_x in (
        ("C0", BEFORE, "Pha 1 đo lại (C0)", 112),
        ("Cf", AFTER, "Pha 2 (Cf)", 370),
    ):
        for rep, dash in ((1, ""), (2, "7 5")):
            run = Run(RESULTS / FINAL / f"{config}_w2_capacityauto_r{rep}")
            points = [(x(step["target"]), y(step["p95"])) for step in capacity_steps(run)]
            for start, end in zip(points, points[1:]):
                marks.append(line(*start, *end, color, 2.5, dash))
            for px, py in points:
                fill = color if rep == 1 else "#f8fbfd"
                marks.append(f'<circle cx="{px:g}" cy="{py:g}" r="4" fill="{fill}" stroke="{color}" stroke-width="2"/>')
        marks.extend((line(legend_x, 460, legend_x + 28, 460, color, 4), label(legend_x + 38, 466, legend)))
    marks.extend((line(625, 460, 655, 460, INK, 2, "7 5"), label(665, 466, "Lần 2 (nét đứt)")))
    write_chart(
        "phase2-w2-capacity.svg", 520, "W2 · Độ trễ khi tăng tải",
        "Hai cấu hình 1 instance chạy xen kẽ trên cùng máy Kaggle. Chỉ vẽ các bậc có quan sát.",
        f"Nguồn  bench/results/{FINAL} · k6-summary.json theo từng bậc tải", marks,
    )


def metric_panel(left, title, values, ticks, value_format, threshold=None):
    width = 360
    marks = [label(left, 125, title, 18, bold=True)]
    for tick in ticks:
        px = left + width * tick / ticks[-1]
        marks.extend((line(px, 149, px, 293), label(px, 317, tick, 14, "middle")))
    if threshold is not None:
        px = left + width * threshold / ticks[-1]
        marks.extend((line(px, 149, px, 293, INK, 1, "3 4"), label(px + 6, 148, "SLO 200 ms", 13)))
    for (value, color, description), py in zip(values, (176, 246), strict=True):
        marks.append(label(left, py - 5, description, 15))
        end = left + width * value / ticks[-1]
        if value:
            marks.append(f'<rect x="{left}" y="{py}" width="{end - left:g}" height="24" rx="3" fill="{color}"/>')
        marks.append(label(end + 7, py + 18, value_format(value), 15, bold=True))
    return marks


def series(session, workload, level, config, field):
    rows = read_csv(RESULTS / session / "summary.csv")
    values = [
        float(row[field]) for row in rows
        if (row["workload"], row["level"], row["config"], row["status"], row["profiled"])
        == (workload, str(level), config, "ok", "False")
    ]
    if len(values) != 2:
        raise ValueError(f"{session}/{config}/{workload}: cần đúng hai lần đo {field}")
    return values


def collab_chart():
    conflict, propagation = [], []
    for cfg, color, name in (("C7", BEFORE, "Trước B8 · PUT"), ("C8", AFTER, "Sau B8 · PATCH + STOMP")):
        runs = [Run(RESULTS / COLLAB / f"{cfg}_w4_closed20_r{rep}") for rep in (1, 2)]
        rate = median(run.value("collab_conflict{phase:measure}", "rate") for run in runs)
        delay = median(run.value("collab_propagation{phase:measure}", "p(95)") for run in runs)
        conflict.append((100 * rate, color, name))
        propagation.append((delay, color, name))
    marks = metric_panel(42, "HTTP 409 (% số lần ghi)", conflict, (0, 25, 50, 75, 100),
                         lambda value: f"{value:.1f}%".replace(".", ","))
    marks += metric_panel(526, "p95 lan truyền (ms)", propagation, (0, 1000, 2000, 3000),
                          lambda value: f"{value:,.0f}".replace(",", "."), QA_C1_PROPAGATION_MS)
    write_chart(
        "phase2-w4-collaboration.svg", 373, "W4 · 20 người cùng sửa một sơ đồ",
        "Hai cấu hình 1 instance. Mỗi người sửa một node. Trung vị của hai lượt đo cho mỗi cấu hình.",
        f"Nguồn  bench/results/{COLLAB} · k6-summary.json của W4", marks,
    )


def export_chart():
    configs = (("C6s", BEFORE, "Đồng bộ · trong API"), ("C6", AFTER, "Hàng đợi · 1 worker"))
    latency = [
        (median(series(EXPORT, "w6", 400, cfg, "w6_p95_during")), color, name)
        for cfg, color, name in configs
    ]
    files = []
    for cfg, color, name in configs:
        done = series(EXPORT, "w6", 400, cfg, "w6_done")
        requested = series(EXPORT, "w6", 400, cfg, "w6_requested")
        files.append((sum(done), color, name))
        if sum(requested) != 60:
            raise ValueError(f"{cfg}: cần 60 yêu cầu xuất từ hai lượt đo")
    marks = metric_panel(42, "p95 API trong đợt xuất (ms)", latency, (0, 60, 120, 180, 240),
                         lambda value: f"{value:.1f}".replace(".", ","))
    marks += metric_panel(526, "File trả được (tổng hai lượt)", files, (0, 15, 30, 45, 60),
                          lambda value: f"{value:g}/60")
    write_chart(
        "phase2-w6-export.svg", 373, "W6 · Đợt xuất PNG sơ đồ lớn",
        "30 yêu cầu mỗi lượt trên nền W2 400 req/s. API và worker dùng chung 3 vCPU của hệ thống.",
        f"Nguồn  bench/results/{EXPORT}/summary.csv", marks,
    )


if __name__ == "__main__":
    IMAGES.mkdir(parents=True, exist_ok=True)
    capacity_chart()
    collab_chart()
    export_chart()
