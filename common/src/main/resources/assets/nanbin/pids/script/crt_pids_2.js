include(Resources.id("jsblock:scripts/pids_util.js"));

var FONT_CJK = "nanbin:sourcehansanssc_bold";
var AD_X = 3.1, AD_Y = 8.1, AD_W = 94.4, AD_H = 60.8;

function create(ctx, state, pids) {
    print("Hello World ^^");
}
function render(ctx, state, pids) {
    //定义类
    let firstColText1 = "本次列车终点站|The Train Terminal";
    let thirdColText1 = "下次列车终点站|Next Train Terminal";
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
    let TextArrivalTime = "到达时间|Arrival Time";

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
        .text("重庆捷龙轨道交通广告")
        .color(0xFFFFFF)
        .pos(0.376 * w, 0.02 * h)
        .size(0.68 * w, 0.09 * h)
        .scale(0.7)
        .font(FONT_CJK)
        .centerAlign()
        .stretchXY()
        .draw(ctx);

    Text.create("To")
        .text(TextUtil.cycleString("开往|To"))
        .color(0xFFFFFF)
        .pos(0.865 * w, 0.08 * h)
        .size(0.26 * w, 0.04 * h)
        .scaleXY()
        .font(FONT_CJK)
        .centerAlign()
        .draw(ctx);

    Text.create("End Stop")
        .text(TextUtil.cycleString(dest0))
        .color(0xFFFFFF)
        .pos(0.865 * w, 0.12 * h)
        .size(0.26 * w, 0.04 * h)
        .scaleXY()
        .font(FONT_CJK)
        .centerAlign()
        .draw(ctx);

// ------------------------------------ 此处开始为第一信息
    Text.create("firstColText1")
        .text(TextUtil.cycleString(firstColText1))
        .color(whiteColor)
        .pos(0.865 * w, 0.235 * h)
        .size(0.26 * w, 0.05 * h)
        .scaleXY()
        .font(FONT_CJK)
        .centerAlign()
        .draw(ctx);

    //TODO
    Text.create("secondColText1")
        .text(TextUtil.cycleString(dest0))
        .color(whiteColor)
        .pos(0.865 * w, 0.286 * h)
        .size(0.26 * w, 0.04 * h)
        .scaleXY()
        .font(FONT_CJK)
        .centerAlign()
        .draw(ctx);

    Text.create("arrivalTime1")
        .text(TextUtil.cycleString(TextArrivalTime))
        .color(whiteColor)
        .pos(0.865 * w, 0.385 * h)
        .size(0.26 * w, 0.04 * h)
        .scaleXY()
        .font(FONT_CJK)
        .centerAlign()
        .draw(ctx);

    if (ftime >= 0) {
        Text.create("ftime")
        .text(TextUtil.cycleString(reftime))
        .color(whiteColor)
        .pos(0.865 * w, 0.436 * h)
        .size(0.26 * w, 0.08 * h)
        .scaleXY()
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);
    }
// ------------------------------------ 此处开始为第二信息
    Text.create("thirdColText1")
        .text(TextUtil.cycleString(thirdColText1))
        .color(whiteColor)
        .pos(0.865 * w, 0.612 * h)
        .size(0.26 * w, 0.05 * h)
        .scaleXY()
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    //TODO
    Text.create("fourthColText1")
        .text(TextUtil.cycleString(dest1))
        .color(whiteColor)
        .pos(0.865 * w, 0.66 * h)
        .size(0.26 * w, 0.04 * h)
        .scaleXY()
        .centerAlign()
        .font(FONT_CJK)
        .centerAlign()
        .draw(ctx);

    Text.create("arrivalTime2")
        .text(TextUtil.cycleString(TextArrivalTime))
        .color(whiteColor)
        .pos(0.865 * w, 0.713 * h)
        .size(0.26 * w, 0.04 * h)
        .scaleXY()
        .font(FONT_CJK)
        .centerAlign()
        .draw(ctx);

    if (stime >= 0) {
        Text.create("stime")
        .text(TextUtil.cycleString(restime))
        .color(whiteColor)
        .pos(0.865 * w, 0.754 * h)
        .size(0.26 * w, 0.07 * h)
        .scaleXY()
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);
    }

//-----------------------------------------------此次开始为附加信息
    Text.create("Date")
        .text(TextUtil.cycleString(dateText()))
        .color(0xFFFFFF)
        .pos(0.865 * w, 0.87 * h)
        .size(0.26 * w, 0.04 * h)
        .scaleXY()
        .centerAlign()
        .font(FONT_CJK)
        .draw(ctx);

    Text.create("Clock")
        .text(PIDSUtil.formatTime(MinecraftClient.worldDayTime(), true))
        .color(0xFFFFFF)
        .pos(0.865 * w, 0.92 * h)
        .size(0.26 * w, 0.05 * h)
        .scaleXY()
        .font(FONT_CJK)
        .centerAlign()
        .draw(ctx);


    //屏幕下方滚动条
    Text.create("customMsg")
        .text(TextUtil.cycleString(pids.getCustomMessage(0)))
        .pos(0.03 * w, 0.90 * h)
        .color(0xFFFFFF)
        .scale(0.6)
        .size(1.1 * w, 0.06 * h)
        .marquee()
        .font(FONT_CJK)
        .draw(ctx);

//------------------------------------------------即将到站的提示页
/*
let TimeSet = first.arrivalTime() - Date.now() / 60000;
    if(TimeSet <= 2, TimeSet >= 1.8){
        //-----覆盖原页面！！！！
        Texture.create("Background1")
            .texture("nanbin:pids/image/bg1.png")
            .size(pids.width, pids.height)
            .draw(ctx);
    }
*/

}
function dispose(ctx, state, pids) {
    print("Goodbye World ^^;");
}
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