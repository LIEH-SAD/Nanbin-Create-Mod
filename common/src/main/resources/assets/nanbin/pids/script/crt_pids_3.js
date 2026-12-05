include(Resources.id("jsblock:scripts/pids_util.js"));

// 背景：蓝色底图 nanbin:pids/image/crt_pids_3.png（1024×512 → 136×76 单位，x÷7.53、y÷6.74）。
// 实测结构：左侧广告区 0–764 px / 0–410 px，右侧信息栏 790–1014 px，底部滚动条 410–480 px。
// 字体 ID：MC 的字体 ID = assets/<命名空间>/font/ 目录内的相对路径（去掉 .json），
// 所以 assets/nanbin/font/sourcehansanssc_bold.json 的 ID 是 "nanbin:sourcehansanssc_bold"。
var FONT_CJK = "nanbin:sourcehansanssc_bold";
var FONT_LATIN = "nanbin:sourcesans3_semibold";

var COL_CENTER = 120;   // 右侧信息栏中心（105 ~ 135）
var WHITE = 0xFFFFFF;

function create(ctx, state, pids) {
    print("Hello World ^^");
}
function render(ctx, state, pids) {
    //到站信息（没有到站数据时留空，避免脚本每帧报错）
    let arrivals = pids.arrivals();
    let first = arrivals.get(0);
    let next = arrivals.get(1);
    let dest0 = first != null ? first.destination() : "";
    let dest1 = next != null ? next.destination() : "";
    let min0 = first != null ? minutesUntil(first.arrivalTime()) : -1;
    let min1 = next != null ? minutesUntil(next.arrivalTime()) : -1;

    //背景图片
    Texture.create("Background")
    .texture("nanbin:pids/image/crt_pids_3.png")
    .size(pids.width, pids.height)
    .draw(ctx);

    //小广告（16:9，居中放进左侧区域）
    /*
    to developer
    最好选择16：9的图片
    */
    Texture.create("Advertisement")
    .texture("mtr:textures/texture/advertisement.png")
    .pos(0, 1.9)
    .size(101.5, 57.1)
    .draw(ctx);

    // ── 右上：开往 ───────────────────────────────────────────────────────────
    Text.create("ToLabel")
        .text(TextUtil.cycleString("开往|To"))
        .color(WHITE)
        .pos(COL_CENTER, 2.0)
        .scale(0.35)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    Text.create("ToDestination")
        .text(dest0)
        .color(WHITE)
        .pos(COL_CENTER, 6.0)
        .scale(0.45)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    // ── 中上：本次列车 ───────────────────────────────────────────────────────
    Text.create("FirstTrainLabel")
        .text(TextUtil.cycleString("本次列车：|This Train:"))
        .color(WHITE)
        .pos(COL_CENTER, 12.0)
        .scale(0.4)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    Text.create("FirstTrainDestination")
        .text(TextUtil.cycleString("开往：") + dest0)
        .color(WHITE)
        .pos(COL_CENTER, 16.5)
        .scale(0.45)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    Text.create("FirstTrainEtaLabel")
        .text(TextUtil.cycleString("到站时间|Arrival Time"))
        .color(WHITE)
        .pos(COL_CENTER, 21.5)
        .scale(0.4)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    if (min0 >= 0) {
        Text.create("FirstTrainEta")
        .text(TextUtil.cycleString(etaText(min0)))
        .color(WHITE)
        .pos(COL_CENTER, 25.0)
        .scale(0.9)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);
    }

    // ── 中下：下次列车 ───────────────────────────────────────────────────────
    Text.create("NextTrainLabel")
        .text(TextUtil.cycleString("下次列车：|Next Train:"))
        .color(WHITE)
        .pos(COL_CENTER, 38.0)
        .scale(0.35)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    Text.create("NextTrainDestination")
        .text(TextUtil.cycleString("开往：") + dest1)
        .color(WHITE)
        .pos(COL_CENTER, 42.0)
        .scale(0.4)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    Text.create("NextTrainEtaLabel")
        .text(TextUtil.cycleString("到站时间|Arrival Time"))
        .color(WHITE)
        .pos(COL_CENTER, 47.0)
        .scale(0.35)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    if (min1 >= 0) {
        Text.create("NextTrainEta")
        .text(TextUtil.cycleString(etaText(min1)))
        .color(WHITE)
        .pos(COL_CENTER, 50.5)
        .scale(0.7)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);
    }

    // ── 右下：日期 / 星期 / 时钟 ─────────────────────────────────────────────
    Text.create("Date")
        .text(TextUtil.cycleString(dateText()))
        .color(WHITE)
        .pos(COL_CENTER, 60.0)
        .scale(0.3)
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    Text.create("Clock")
        .text(PIDSUtil.formatTime(MinecraftClient.worldDayTime(), true))
        .color(WHITE)
        .pos(COL_CENTER, 63.5)
        .scale(0.4)
        .centerAlign()
        .font(FONT_LATIN)
        .draw(ctx);

    // ── 底部滚动条（避开左下角台标）──────────────────────────────────────────
    Text.create("customMsg")
        .text(TextUtil.cycleString(pids.getCustomMessage(0)))
        .color(WHITE)
        .scale(0.34)
        .size(88, 4.3)
        .marquee()
        .pos(15, 62.0)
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
