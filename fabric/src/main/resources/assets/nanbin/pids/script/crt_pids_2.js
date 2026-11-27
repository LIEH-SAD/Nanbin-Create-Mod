include(Resources.id("jsblock:scripts/pids_util.js"));

var FONT_CJK = "nanbin:sourcehansanssc_bold";
var AD_X = 3.1, AD_Y = 8.1, AD_W = 94.4, AD_H = 60.8;

function create(ctx, state, pids) {
    print("Hello World ^^");
}
function render(ctx, state, pids) {
    //定义类
    let firstColText1 = "本次列车：|This Train:";
    let secondColText1 = "开往：|To: ";
    let thirdColText1 = "下次列车：|Next Train:";
    let min_zh = "分钟";
    let min_en = "Min";
    let whiteColor = 0xFFFFFF;

    //到站信息（没有到站数据时留空，避免脚本每帧报错）
    let arrivals = pids.arrivals();
    let first = arrivals.get(0);
    let next = arrivals.get(1);
    let dest0 = first != null ? first.destination() : "";
    let dest1 = next != null ? next.destination() : "";
    let ftime = first != null ? Math.ceil((first.arrivalTime() - Date.now()) / 60000) : -1;
    let stime = next != null ? Math.ceil((next.arrivalTime() - Date.now()) / 60000) : -1;

    //判断逻辑
    let reftime = ""
    let restime = ""
    if (ftime >= 0) {
        if (ftime < 2){
            reftime = "即将到达|Approaching";
        }
        else{
            reftime = ftime + min_zh +"|" +ftime + min_en
        }
    }

    if (stime >= 0) {
        if (stime < 2){
            restime = "即将到达|Approaching";
        }
        else{
            restime = stime + min_zh +"|" +stime + min_en
        }
    }

    let w = pids.width;
    let h = pids.height;

    //背景图片
    Texture.create("Background")
        .texture("nanbin:pids/image/crt_pids_2.png")
        .size(pids.width, pids.height)
        .draw(ctx);

    //小广告（16:9，居中放进照片里的黑色屏区域）
    Texture.create("Advertisement")
        .texture("mtr:textures/texture/advertisement.png")
        .pos(AD_X, AD_Y + (AD_H - AD_W * 9 / 16) / 2)
        .size(AD_W, AD_W * 9 / 16)
        .draw(ctx);

    //文字渲染
    Text.create("Title")
        .text("重庆轨道交通集团")
        .color(0xFFFFFF)
        .pos(0.376 * w, 0.03 * h)
        .size(0.68 * w, 0.14 * h)
        .scale(0.7)
        .font(FONT_CJK)
        .centerAlign()
        .stretchXY()
        .draw(ctx);

    Text.create("End Stop")
        .text(TextUtil.cycleString(dest0))
        .color(0xFFFFFF)
        .pos(132, 3)
        .scale(0.5)
        .font(FONT_CJK)
        .rightAlign()
        .draw(ctx);

    Text.create("Clock")
        .text(PIDSUtil.formatTime(MinecraftClient.worldDayTime(), true))
        .color(0xFFFFFF)
        .pos(132, 66)
        .scale(0.6)
        .font(FONT_CJK)
        .rightAlign()
        .draw(ctx);

    Text.create("firstColText1")
        .text(TextUtil.cycleString(firstColText1))
        .color(whiteColor)
        .pos(104, 18)
        .scale(0.45)
        .font(FONT_CJK)
        .draw(ctx);

    Text.create("secondColText1")
        .text(TextUtil.cycleString(secondColText1 + dest0))
        .color(whiteColor)
        .pos(104, 24)
        .size(35, 18)
        .scale(0.4)
        .font(FONT_CJK)
        .draw(ctx);

    if (ftime >= 0) {
        Text.create("ftime")
        .text(TextUtil.cycleString(reftime))
        .color(whiteColor)
        .pos(104, 33)
        .size(35, 18)
        .scale(0.8)
        .font(FONT_CJK)
        .draw(ctx);
    }

    Text.create("thirdColText1")
        .text(TextUtil.cycleString(thirdColText1))
        .color(whiteColor)
        .pos(104, 47)
        .scale(0.45)
        .font(FONT_CJK)
        .draw(ctx);

    Text.create("fourthColText1")
        .text(TextUtil.cycleString(secondColText1 + dest1))
        .color(whiteColor)
        .pos(104, 53)
        .size(35, 18)
        .scale(0.4)
        .font(FONT_CJK)
        .draw(ctx);

    if (stime >= 0) {
        Text.create("stime")
        .text(TextUtil.cycleString(restime))
        .color(whiteColor)
        .pos(104, 58)
        .size(35, 18)
        .scale(0.8)
        .font(FONT_CJK)
        .draw(ctx);
    }

    //屏幕下方滚动条
    Text.create("customMsg")
        .text(TextUtil.cycleString(pids.getCustomMessage(0)))
        .pos(0.03 * w, 0.90 * h)
        .color(0xFFFFFF)
        .scale(0.6)
        .size(0.89 * w, 0.06 * h)
        .marquee()
        .font(FONT_CJK)
        .draw(ctx);
}
function dispose(ctx, state, pids) {
    print("Goodbye World ^^;");
}
