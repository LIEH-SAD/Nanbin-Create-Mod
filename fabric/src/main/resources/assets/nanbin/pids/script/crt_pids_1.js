include(Resources.id("jsblock:scripts/pids_util.js"));

// ─────────────────────────────────────────────────────────────────────────────
// 背景：直接使用真实照片 nanbin:pids/image/crt_pids_2.png（2176×1088 → 136×76 单位）。
// 照片实测结构（像素 → 单位，x÷16、y÷14.32）：
//   · 左侧黑色屏（广告区）  x 50–1560、y 116–986  →  3.1–97.5 / 8.1–68.9
//   · 屏幕下方黑色边条      y 986–1052            →  68.9–73.5（滚动条放这里）
//   · 右侧信息栏            x 1566–2176           →  97.9–136（中心 117）
//   · 顶部边框              y 0–116               →  0–8.1（标题/电话放这里）
//
// 字体 ID：MC 的字体 ID = 「assets/<命名空间>/font/ 目录内的相对路径」去掉 .json
//   assets/nanbin/font/sourcehansanssc_bold.json → "nanbin:sourcehansanssc_bold"
//   assets/nanbin/font/sourcesans3_semibold.json → "nanbin:sourcesans3_semibold"
// 行高：这两个字体 JSON 的 size 都是 12，所以 scale 1 时一行约占 12 个单位。
// ─────────────────────────────────────────────────────────────────────────────
var FONT_CJK = "nanbin:sourcehansanssc_bold";     // 思源黑体 Bold：中英混排
var FONT_LATIN = "nanbin:sourcesans3_semibold";  // Source Sans 3 Semibold：纯数字/拉丁

var BG = "nanbin:pids/image/crt_pids_2.png";

var AD_X = 3.1, AD_Y = 8.1, AD_W = 94.4, AD_H = 60.8;   // 黑色屏（广告区）
var TICKER_X = 4, TICKER_Y = 69.2, TICKER_W = 93, TICKER_H = 4;  // 屏幕下方边条
var COL_CENTER = 117;                                  // 右侧信息栏中心
var WHITE = 0xFFFFFF;

function create(ctx, state, pids) {
    print("Hello World ^^");
}

function render(ctx, state, pids) {
    // ── 背景照片 ─────────────────────────────────────────────────────────────
    Texture.create("Background")
    .texture(BG)
    .size(pids.width, pids.height)
    .draw(ctx);

    // ── 左侧广告（16:9，居中放进黑色屏区域）────────────────────────────────
    Texture.create("Advertisement")
    .texture("mtr:textures/texture/advertisement.png")
    .pos(AD_X, AD_Y + (AD_H - AD_W * 9 / 16) / 2)
    .size(AD_W, AD_W * 9 / 16)
    .draw(ctx);

    // ── 到站信息（没有到站数据时全部留空，避免脚本每帧抛异常）────────────────
    let arrivals = pids.arrivals();
    let first = arrivals.get(0);
    let next = arrivals.get(1);
    let dest0 = first != null ? first.destination() : "";
    let dest1 = next != null ? next.destination() : "";
    let min0 = first != null ? minutesUntil(first.arrivalTime()) : -1;
    let min1 = next != null ? minutesUntil(next.arrivalTime()) : -1;

    // ── 顶部边框：单位名称 + 广告位电话（参考图左上角）────────────────────────
    Text.create("Title")
    .text(TextUtil.cycleString("重庆轨道交通集团"))
    .color(WHITE)
    .pos(4, 1.2)
    .scale(0.5)
    .font(FONT_CJK)
    .draw(ctx);

    Text.create("Phone")
    .text("023 63359407")
    .color(WHITE)
    .pos(132, 1.6)
    .scale(0.4)
    .rightAlign()
    .font(FONT_LATIN)
    .draw(ctx);

    // ── 右上：开往（参考图 "To BiShan"）─────────────────────────────────────
    Text.create("ToLabel")
    .text(TextUtil.cycleString("开往|To"))
    .color(WHITE)
    .pos(COL_CENTER, 4.0)
    .scale(0.35)
    .centerAlign()
    .font(FONT_CJK)
    .draw(ctx);

    Text.create("ToDestination")
    .text(dest0)
    .color(WHITE)
    .pos(COL_CENTER, 8.2)
    .scale(0.45)
    .centerAlign()
    .font(FONT_CJK)
    .draw(ctx);

    // ── 中上：本次列车（参考图 "The Train Terminal / Arrival Time / 1Min"）────
    Text.create("FirstTrainLabel")
    .text(TextUtil.cycleString("本次列车：|This Train:"))
    .color(WHITE)
    .pos(COL_CENTER, 16.0)
    .scale(0.4)
    .centerAlign()
    .font(FONT_CJK)
    .draw(ctx);

    Text.create("FirstTrainDestination")
    .text(TextUtil.cycleString("开往：") + dest0)
    .color(WHITE)
    .pos(COL_CENTER, 21.0)
    .scale(0.45)
    .centerAlign()
    .font(FONT_CJK)
    .draw(ctx);

    Text.create("FirstTrainEtaLabel")
    .text(TextUtil.cycleString("到站时间|Arrival Time"))
    .color(WHITE)
    .pos(COL_CENTER, 26.6)
    .scale(0.4)
    .centerAlign()
    .font(FONT_CJK)
    .draw(ctx);

    if (min0 >= 0) {
        Text.create("FirstTrainEta")
        .text(TextUtil.cycleString(etaText(min0)))
        .color(WHITE)
        .pos(COL_CENTER, 30.0)
        .scale(0.9)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);
    }

    // ── 中下：下次列车（参考图 "Next Train Terminal / Arrival Time / 6Min"）────
    Text.create("NextTrainLabel")
    .text(TextUtil.cycleString("下次列车：|Next Train:"))
    .color(WHITE)
    .pos(COL_CENTER, 44.8)
    .scale(0.35)
    .centerAlign()
    .font(FONT_CJK)
    .draw(ctx);

    Text.create("NextTrainDestination")
    .text(TextUtil.cycleString("开往：") + dest1)
    .color(WHITE)
    .pos(COL_CENTER, 49.2)
    .scale(0.4)
    .centerAlign()
    .font(FONT_CJK)
    .draw(ctx);

    Text.create("NextTrainEtaLabel")
    .text(TextUtil.cycleString("到站时间|Arrival Time"))
    .color(WHITE)
    .pos(COL_CENTER, 54.2)
    .scale(0.35)
    .centerAlign()
    .font(FONT_CJK)
    .draw(ctx);

    if (min1 >= 0) {
        Text.create("NextTrainEta")
        .text(TextUtil.cycleString(etaText(min1)))
        .color(WHITE)
        .pos(COL_CENTER, 58.6)
        .scale(0.7)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);
    }

    // ── 右下：日期 / 星期 / 时钟（参考图右下角）──────────────────────────────
    Text.create("Date")
    .text(TextUtil.cycleString(dateText()))
    .color(WHITE)
    .pos(COL_CENTER, 67.2)
    .scale(0.3)
    .centerAlign()
    .font(FONT_CJK)
    .draw(ctx);

    Text.create("Clock")
    .text(PIDSUtil.formatTime(MinecraftClient.worldDayTime(), true))
    .color(WHITE)
    .pos(COL_CENTER, 70.6)
    .scale(0.4)
    .centerAlign()
    .font(FONT_LATIN)
    .draw(ctx);

    // ── 屏幕下方滚动条（参考图底部横幅）──────────────────────────────────────
    Text.create("CustomMessage")
    .text(TextUtil.cycleString(pids.getCustomMessage(0)))
    .color(WHITE)
    .pos(TICKER_X, TICKER_Y)
    .size(TICKER_W, TICKER_H)
    .scale(0.33)
    .marquee()
    .font(FONT_CJK)
    .draw(ctx);
}

function dispose(ctx, state, pids) {
    print("Goodbye World ^^;");
}

// 距离到站还有多少分钟（向上取整）
function minutesUntil(arrivalTime) {
    return Math.ceil((arrivalTime - Date.now()) / 60000);
}

// 大号到站时间：1 分钟内显示"即将到达"，否则显示"X分钟|XMin"
function etaText(minutes) {
    if (minutes <= 1) {
        return "即将到达|Approaching";
    }
    return minutes + "分钟|" + minutes + "Min";
}

// 日期 + 星期（中英双语）
function dateText() {
    let now = new Date();
    let months = ["1月", "2月", "3月", "4月", "5月", "6月", "7月", "8月", "9月", "10月", "11月", "12月"];
    let monthsEn = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
    let weeks = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];
    let weeksEn = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];
    let month = now.getMonth();
    let day = now.getDate();
    let week = now.getDay();
    return months[month] + day + "日 " + weeks[week] + "|" + day + " " + monthsEn[month] + " " + weeksEn[week];
}
