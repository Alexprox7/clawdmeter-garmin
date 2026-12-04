import Toybox.Application;
import Toybox.Background;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;
import Toybox.WatchUi;

(:background)
class ClawdApp extends Application.AppBase {
    function initialize() {
        AppBase.initialize();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        Background.registerForTemporalEvent(new Time.Duration(5 * 60)); // 5 min is the platform minimum
        return [new ClawdView()];
    }

    function getServiceDelegate() as [System.ServiceDelegate] {
        return [new ClawdService()];
    }

    function onBackgroundData(data as Application.PersistableType) as Void {
        if (data instanceof String) {
            Application.Storage.setValue("d", data);
            WatchUi.requestUpdate();
        }
    }
}

// Runs every 5 minutes in the background: fetches the latest line the PC bridge published.
(:background)
class ClawdService extends System.ServiceDelegate {

    function initialize() {
        ServiceDelegate.initialize();
    }

    function onTemporalEvent() as Void {
        Communications.makeWebRequest("https://ntfy.sh/" + Cfg.TOPIC + "/raw",
            {"poll" => "1", "since" => "latest"},
            {:method => Communications.HTTP_REQUEST_METHOD_GET,
             :responseType => Communications.HTTP_RESPONSE_CONTENT_TYPE_TEXT_PLAIN},
            method(:onResponse));
    }

    function onResponse(code as Number, data as String or Null) as Void {
        // ntfy keeps messages ~12 h: an empty answer keeps the last reading, whose age is shown
        Background.exit(code == 200 && data != null && data.length() > 0 ? data : null);
    }
}
