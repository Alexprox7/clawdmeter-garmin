import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;
import Toybox.Time.Gregorian;
import Toybox.Timer;
import Toybox.WatchUi;

const ORANGE = 0xD97757;
const SHADE = 0xBF694D;
const GRAY = 0x8B8B8B;
const TRACK = 0x2A2A2A;
const RED = 0xE5484D;
const SPRITE_COLORS = [0x2E2E2E, 0xD97757, 0xBF694D, 0x8B8B8B]; // ink, body, shade, props
const BUSY_MAX_S = 30 * 60; // no update for this long while "busy" = the session died without a Stop

class ClawdView extends WatchUi.WatchFace {
    var _timer as Timer.Timer?;
    var _tick as Number = 0;
    var _asleep as Boolean = false;
    var _task as Number = 0; // which of Clawd's tasks plays while Claude works; next one on every wake

    function initialize() {
        WatchFace.initialize();
    }

    // Animation runs only while the watch is awake (~10 s after a wrist turn) and only when there is news:
    // Claude working or asking for you. Idle Clawd is a still frame, so a glance costs one draw, not ~110.
    function onShow() as Void { WatchUi.requestUpdate(); }
    function onHide() as Void { stopAnim(); }
    function onExitSleep() as Void { _asleep = false; _task++; WatchUi.requestUpdate(); }
    function onEnterSleep() as Void { _asleep = true; stopAnim(); WatchUi.requestUpdate(); }

    function startAnim() as Void {
        if (_timer == null && !_asleep && !Cfg.LITE) {
            _timer = new Timer.Timer();
            _timer.start(method(:onTick), 90, true); // the GIFs' own 90 ms frame time
        }
    }

    function stopAnim() as Void {
        if (_timer != null) {
            _timer.stop();
            _timer = null;
        }
        _tick = 0; // still pose = first frame
    }

    function onTick() as Void {
        _tick++;
        WatchUi.requestUpdate();
    }

    // "v1,s,sr,w,wr,busy,alert,ts" -> [s, sr, w, wr, busy, alert, ts] or null
    function readData() as Array<Number>? {
        var d = Application.Storage.getValue("d");
        if (!(d instanceof String) || d.length() < 4 || !d.substring(0, 3).equals("v1,")) {
            return null;
        }
        var nl = d.find("\n");
        var s = d.substring(3, nl == null ? d.length() : nl) as String;
        var out = [] as Array<Number>;
        while (true) {
            var i = s.find(",");
            var n = (i == null ? s : s.substring(0, i) as String).toNumber();
            if (n == null) { return null; }
            out.add(n);
            if (i == null) { break; }
            s = s.substring(i + 1, s.length()) as String;
        }
        return out.size() == 7 ? out : null;
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();

        var clock = System.getClockTime();
        var time = clock.hour.format("%02d") + ":" + clock.min.format("%02d");
        var d = readData();
        var now = Time.now().value();
        var alert = d != null && d[5] == 1;

        if (_asleep) {
            // Always-on AMOLED: little lit, and moved every minute against burn-in.
            var dx = (clock.min % 5 - 2) * 6;
            var dy = (clock.min % 3 - 1) * 8;
            dc.setColor(GRAY, Graphics.COLOR_TRANSPARENT);
            dc.drawText(w / 2 + dx, h / 2 - 40 + dy, Graphics.FONT_NUMBER_MEDIUM, time, Graphics.TEXT_JUSTIFY_CENTER);
            if (alert) {
                dc.setColor(ORANGE, Graphics.COLOR_TRANSPARENT);
                dc.drawText(w / 2 + dx, h / 2 + 40 + dy, Graphics.FONT_SMALL, "Claude ti cerca", Graphics.TEXT_JUSTIFY_CENTER);
            }
            return;
        }

        // time + date (or the alert)
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, 6, Graphics.FONT_NUMBER_MEDIUM, time, Graphics.TEXT_JUSTIFY_CENTER);
        // bottom up: footer, two meters, Clawd standing on the first meter
        var fh = dc.getFontHeight(Graphics.FONT_XTINY);
        var footY = h - fh - 12;
        var m2 = footY - fh - 14;
        var m1 = m2 - fh - 14;
        var oy = m1 - 6 - 37 * 5;
        var ox = (w - 55 * 5) / 2;
        if (alert) {
            dc.setColor(ORANGE, Graphics.COLOR_TRANSPARENT);
            dc.drawText(w / 2, footY, Graphics.FONT_XTINY, "CLAUDE TI CERCA!", Graphics.TEXT_JUSTIFY_CENTER);
            if ((_tick / 6) % 2 == 0) { // blinking frame, ~0.5 s
                dc.setPenWidth(6);
                dc.drawRoundedRectangle(3, 3, w - 6, h - 6, 30);
            }
        } else {
            var g = Gregorian.info(Time.now(), Time.FORMAT_MEDIUM);
            dc.setColor(GRAY, Graphics.COLOR_TRANSPARENT);
            dc.drawText(w / 2, 82, Graphics.FONT_XTINY, g.day_of_week + " " + g.day + " " + g.month, Graphics.TEXT_JUSTIFY_CENTER);
        }

        // Clawd: 55x37 art-pixel stage at 5 px each
        var busy = d != null && d[4] == 1 && now - d[6] < BUSY_MAX_S;
        if (alert || busy) { startAnim(); } else { stopAnim(); }
        if (alert) {
            drawClawd(dc, ClawdFrames.ALERT, ClawdFrames.ALERT_OFFS, ClawdFrames.ALERT_SEQ, ox, oy);
        } else if (busy && _task % 3 == 0) {
            drawClawd(dc, ClawdFrames.LAPTOP, ClawdFrames.LAPTOP_OFFS, ClawdFrames.LAPTOP_SEQ, ox, oy);
        } else if (busy && _task % 3 == 1) {
            drawClawd(dc, ClawdFrames.MAGNIFIER, ClawdFrames.MAGNIFIER_OFFS, ClawdFrames.MAGNIFIER_SEQ, ox, oy);
        } else if (busy) {
            drawClawd(dc, ClawdFrames.CRAB, ClawdFrames.CRAB_OFFS, ClawdFrames.CRAB_SEQ, ox, oy);
        } else {
            drawClawd(dc, ClawdFrames.IDLE, ClawdFrames.IDLE_OFFS, ClawdFrames.IDLE_SEQ, ox, oy);
        }

        // meters
        if (d == null) {
            dc.setColor(GRAY, Graphics.COLOR_TRANSPARENT);
            dc.drawText(w / 2, m1, Graphics.FONT_XTINY, "In attesa di Claude Code...", Graphics.TEXT_JUSTIFY_CENTER);
            return;
        }
        drawMeter(dc, m1, "5h", d[0], d[1] > now ? "tra " + countdown(d[1] - now) : "");
        drawMeter(dc, m2, "7g", d[2], d[3] > now ? dayTime(d[3]) : "");
        if (alert) { return; }
        dc.setColor(0x555555, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, footY, Graphics.FONT_XTINY, "agg. " + countdown(now - d[6]) + " fa", Graphics.TEXT_JUSTIFY_CENTER);
    }

    function drawClawd(dc as Graphics.Dc, data as ByteArray, offs as Array<Number>, seq as Array<Number>, ox as Number, oy as Number) as Void {
        var f = seq[_tick % seq.size()];
        var color = -1;
        for (var i = offs[f]; i < offs[f + 1]; i += 3) {
            var v = (data[i] << 16) | (data[i + 1] << 8) | data[i + 2]; // x6 y6 w6 color2
            var c = SPRITE_COLORS[v & 3];
            if (c != color) {
                dc.setColor(c, Graphics.COLOR_TRANSPARENT);
                color = c;
            }
            dc.fillRectangle(ox + (v >> 14) * 5, oy + ((v >> 8) & 63) * 5, ((v >> 2) & 63) * 5, 5);
        }
    }

    function drawMeter(dc as Graphics.Dc, y as Number, label as String, pct as Number, sub as String) as Void {
        var x0 = 40;
        var x1 = dc.getWidth() - 40;
        dc.setColor(GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x0, y, Graphics.FONT_XTINY, label + "  " + sub, Graphics.TEXT_JUSTIFY_LEFT);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x1, y, Graphics.FONT_XTINY, pct < 0 ? "--" : pct + "%", Graphics.TEXT_JUSTIFY_RIGHT);
        dc.setColor(TRACK, Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle(x0, y + dc.getFontHeight(Graphics.FONT_XTINY), x1 - x0, 8, 4);
        if (pct > 0) {
            var fill = (x1 - x0) * (pct > 100 ? 100 : pct) / 100;
            dc.setColor(pct >= 90 ? RED : ORANGE, Graphics.COLOR_TRANSPARENT);
            dc.fillRoundedRectangle(x0, y + dc.getFontHeight(Graphics.FONT_XTINY), fill < 8 ? 8 : fill, 8, 4);
        }
    }

    function countdown(s as Number) as String {
        var m = s / 60;
        return m >= 60 ? (m / 60) + "h" + (m % 60).format("%02d") : m + "m";
    }

    function dayTime(t as Number) as String {
        var g = Gregorian.info(new Time.Moment(t), Time.FORMAT_MEDIUM);
        return g.day_of_week + " " + g.hour.format("%02d") + ":" + g.min.format("%02d");
    }
}
