package uz.addon.miniapp;

import android.os.SystemClock;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import uz.addon.common.AddonKeys;
import uz.addon.common.Opt;

/**
 * Mini Apps and in-app web pages go out through the owner's chosen server, so a site sees the
 * server's IP address and not the phone's. WebView is pointed at a small proxy on 127.0.0.1;
 * each connection is carried over TLS to the server, which opens the site and passes the bytes
 * through. The server sees only which site and port is opened: https pages stay encrypted end to end.
 * Telegram's own chats do not use this. YouTube is left direct, as it gains nothing and is heavy.
 * If the server cannot be reached a page does not open, instead of opening from the phone's address.
 */
public final class MiniAppNet {

    private MiniAppNet() {
    }

    /** 0: off; 1: first server (Europe); 2: second server (US). */
    private static final String[] HOSTS = {
            null,
            "miniapp-server-1-production.up.railway.app",
            "miniapp-server-2-production.up.railway.app",
    };
    /** Each server's own time zone, which pages are shown instead of the phone's. */
    private static final String[] ZONES = {null, "Europe/Amsterdam", "America/New_York"};
    private static final String[] DIRECT = {
            "*.youtube.com", "youtube.com", "*.googlevideo.com", "*.ytimg.com",
            "*.youtube-nocookie.com", "youtube-nocookie.com", "*.ggpht.com",
    };

    private static ServerSocket local;
    private static boolean applied;
    private static volatile int chosen;
    private static ExecutorService pool;

    /** True while web pages are meant to go through a server (the WebRTC guard follows this). */
    public static boolean active() {
        return chosen > 0;
    }

    /** For the app's own downloads from web pages: through the same server while one is chosen. */
    public static java.net.Proxy javaProxy() {
        ServerSocket l = local;
        if (!active()) return java.net.Proxy.NO_PROXY;
        // A server is chosen but the local bridge is down: fail instead of going direct.
        if (l == null || l.isClosed()) return new java.net.Proxy(java.net.Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 9));
        return new java.net.Proxy(java.net.Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", l.getLocalPort()));
    }

    /**
     * A long press on a link or a picture in a mini app shows no menu at all: its choices could
     * open the address outside the app (in the phone's browser, with the phone's own address).
     * A long press in a text box still lets him select and paste.
     */
    public static boolean noLinkMenu(int hitType) {
        return hitType == android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE
                || hitType == android.webkit.WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                || hitType == android.webkit.WebView.HitTestResult.IMAGE_TYPE;
    }

    /** Android's own download service can't use our server, so it would show the real IP: stop it while a server is chosen. */
    public static boolean blockSystemDownload(android.content.Context ctx) {
        if (!active()) return false;
        try {
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> android.widget.Toast.makeText(ctx.getApplicationContext(),
                "Mini App serveri yoqilgan: haqiqiy IP ko‘rinmasligi uchun bu yuklab olish o‘chirilgan", android.widget.Toast.LENGTH_LONG).show());
        } catch (Throwable ignore) {}
        return true;
    }

    public static boolean supported() {
        try {
            return WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Applies the saved choice once, if that has not happened yet. Main thread. */
    public static void ensure() {
        if (!applied) apply();
    }

    /** Hides WebRTC from every page and frame of this WebView while pages go through a server. Main thread. */
    public static void guard(android.webkit.WebView view) {
        ensure();
        if (!active()) return;
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                java.util.Set<String> all = java.util.Collections.singleton("*");
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(view, NO_WEBRTC, all);
                int s = chosen;
                if (s > 0 && s < ZONES.length) {
                    androidx.webkit.WebViewCompat.addDocumentStartJavaScript(view, TIME_ZONE.replace("__TZ__", ZONES[s]), all);
                }
            }
        } catch (Throwable ignore) {
        }
    }

    /** WebRTC can reveal the phone's own address around a proxy, so pages here do not get it. */
    private static final String NO_WEBRTC = "(function(){var n=['RTCPeerConnection','webkitRTCPeerConnection','RTCDataChannel',"
            + "'RTCSessionDescription','RTCIceCandidate','RTCRtpSender','RTCRtpReceiver','RTCRtpTransceiver'];"
            + "function strip(w){if(!w)return w;for(var i=0;i<n.length;i++){try{Object.defineProperty(w,n[i],{value:undefined,writable:false,configurable:false});}catch(e){}}return w;}"
            + "strip(window);"
            + "try{var P=HTMLIFrameElement.prototype,cw=Object.getOwnPropertyDescriptor(P,'contentWindow'),cd=Object.getOwnPropertyDescriptor(P,'contentDocument');"
            + "Object.defineProperty(P,'contentWindow',{get:function(){var w=cw.get.call(this);try{strip(w);}catch(e){}return w;},configurable:true});"
            + "Object.defineProperty(P,'contentDocument',{get:function(){var d=cd.get.call(this);try{if(d)strip(d.defaultView);}catch(e){}return d;},configurable:true});}catch(e){}"
            + "try{var fr=window.frames;for(var j=0;j<fr.length;j++){try{strip(fr[j]);}catch(e){}}}catch(e){}"
            + "try{var op=window.open;window.open=function(){var w=op.apply(window,arguments);try{strip(w);}catch(e){}return w;};}catch(e){}"
            + "})();";

    /**
     * The server's time zone in place of the phone's: Date, Intl and their text forms agree with each
     * other, so a page's date sums stay right while it shows the server's local time.
     */
    private static final String TIME_ZONE = "(function(){try{"
            + "var TZ='__TZ__',W=window,OD=W.Date,ODP=OD.prototype,ODTF=Intl.DateTimeFormat;"
            + "var gt=ODP.getTime,st=ODP.setTime,devOff=ODP.getTimezoneOffset;"
            + "var fmt=new ODTF('en-US',{timeZone:TZ,hourCycle:'h23',year:'numeric',month:'numeric',day:'numeric',hour:'numeric',minute:'numeric',second:'numeric'});"
            + "var nameFmt=new ODTF('en-US',{timeZone:TZ,timeZoneName:'long'});"
            + "var cache={},n=0;"
            + "function off(t){if(t!==t)return NaN;var k=Math.floor(t/3600000);var c=cache[k];if(c!==undefined)return c;"
            + "var p=fmt.formatToParts(new OD(k*3600000)),o={};for(var i=0;i<p.length;i++)o[p[i].type]=+p[i].value;"
            + "var y=o.year;if(p.some(function(x){return x.type==='era'&&/B/.test(x.value);}))y=1-y;"
            + "var u=OD.UTC(y,o.month-1,o.day,o.hour%24,o.minute,o.second);var r=Math.round((k*3600000-u)/60000);"
            + "if(++n>5000){cache={};n=0;}cache[k]=r;return r;}"
            + "function loc(t){return new OD(t-off(t)*60000);}"
            + "function fromLocal(L){if(L!==L)return NaN;var u=L+off(L)*60000;return L+off(u)*60000;}"
            + "['FullYear','Month','Date','Day','Hours','Minutes','Seconds','Milliseconds'].forEach(function(nm){var g=ODP['getUTC'+nm];"
            + "ODP['get'+nm]=function(){var t=gt.call(this);return t!==t?NaN:g.call(loc(t));};});"
            + "ODP.getYear=function(){var y=this.getFullYear();return y!==y?NaN:y-1900;};"
            + "ODP.getTimezoneOffset=function(){return off(gt.call(this));};"
            + "['FullYear','Month','Date','Hours','Minutes','Seconds','Milliseconds'].forEach(function(nm){var s=ODP['setUTC'+nm];"
            + "ODP['set'+nm]=function(){var t=gt.call(this);var l;if(t!==t){if(nm!=='FullYear')return NaN;l=new OD(0);}else l=loc(t);s.apply(l,arguments);return st.call(this,fromLocal(gt.call(l)));};});"
            + "var WD=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'],MO=['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];"
            + "function p2(x){return(x<10?'0':'')+x;}"
            + "function yr(y){var s=String(Math.abs(y));while(s.length<4)s='0'+s;return(y<0?'-':'')+s;}"
            + "function ds(l){return WD[l.getUTCDay()]+' '+MO[l.getUTCMonth()]+' '+p2(l.getUTCDate())+' '+yr(l.getUTCFullYear());}"
            + "function tzn(t){try{var p=nameFmt.formatToParts(new OD(t));for(var i=0;i<p.length;i++)if(p[i].type==='timeZoneName')return p[i].value;}catch(e){}return TZ;}"
            + "function ts(l,t){var o=-off(t),a=Math.abs(o);return p2(l.getUTCHours())+':'+p2(l.getUTCMinutes())+':'+p2(l.getUTCSeconds())+' GMT'+(o<0?'-':'+')+p2(Math.floor(a/60))+p2(a%60)+' ('+tzn(t)+')';}"
            + "ODP.toString=function(){var t=gt.call(this);if(t!==t)return'Invalid Date';var l=loc(t);return ds(l)+' '+ts(l,t);};"
            + "ODP.toDateString=function(){var t=gt.call(this);return t!==t?'Invalid Date':ds(loc(t));};"
            + "ODP.toTimeString=function(){var t=gt.call(this);return t!==t?'Invalid Date':ts(loc(t),t);};"
            + "['toLocaleString','toLocaleDateString','toLocaleTimeString'].forEach(function(nm){var f=ODP[nm];"
            + "ODP[nm]=function(l,o){var x={};if(o)for(var k in o)x[k]=o[k];if(x.timeZone===undefined)x.timeZone=TZ;return f.call(this,l,x);};});"
            + "function F(l,o){var x={};if(o)for(var k in o)x[k]=o[k];if(x.timeZone===undefined)x.timeZone=TZ;return new ODTF(l,x);}"
            + "F.prototype=ODTF.prototype;F.supportedLocalesOf=ODTF.supportedLocalesOf;"
            + "try{Object.defineProperty(ODTF.prototype,'constructor',{value:F,writable:true,configurable:true});}catch(e){}"
            + "Intl.DateTimeFormat=F;"
            + "function zoneless(s){return!/(Z|[+-]\\d\\d:?\\d\\d|GMT|UTC)/i.test(s)&&!/^\\s*[+-]?\\d{4,6}-\\d\\d(-\\d\\d)?\\s*$/.test(s);}"
            + "function parse(s){s=String(s);var v=OD.parse(s);if(v!==v||!zoneless(s))return v;var L=v-devOff.call(new OD(v))*60000;return fromLocal(L);}"
            + "function D(a,b,c,d,e,f,g){if(!(this instanceof D))return new OD().toString();var k=arguments.length,r;"
            + "if(k===0)r=new OD();else if(k===1)r=typeof a==='string'?new OD(parse(a)):new OD(a instanceof OD?gt.call(a):a);"
            + "else r=new OD(fromLocal(OD.UTC(a,b,k>2?c:1,k>3?d:0,k>4?e:0,k>5?f:0,k>6?g:0)));"
            + "return r;}"
            + "D.prototype=ODP;D.now=OD.now;D.UTC=OD.UTC;D.parse=parse;"
            + "try{Object.defineProperty(ODP,'constructor',{value:D,writable:true,configurable:true});}catch(e){}"
            + "W.Date=D;"
            + "try{if(W.Temporal&&Temporal.Now){var N=Temporal.Now;N.timeZoneId=function(){return TZ;};"
            + "['plainDateTimeISO','plainDateISO','plainTimeISO','zonedDateTimeISO'].forEach(function(nm){var f=N[nm];if(f)N[nm]=function(z){return f.call(N,z===undefined?TZ:z);};});}}catch(e){}"
            + "}catch(e){}})();";

    /** Applies the saved choice. Call on the main thread. */
    public static synchronized void apply() {
        applied = true;
        int want = Opt.seconds(Opt.MINIAPP_SERVER);
        if (want < 0 || want >= HOSTS.length) want = 0;
        String token = AddonKeys.openrouterKey();
        if (token == null || token.isEmpty() || !supported()) want = 0;
        try {
            if (want == 0) {
                chosen = 0;
                ProxyController.getInstance().clearProxyOverride(Runnable::run, () -> { });
                return;
            }
            chosen = want;
            // if the local proxy cannot start, pages fail to open rather than go out with the phone's own address
            String rule = startLocal() ? "127.0.0.1:" + local.getLocalPort() : "127.0.0.1:9";
            ProxyConfig.Builder b = new ProxyConfig.Builder().addProxyRule(rule);
            for (String d : DIRECT) b.addBypassRule(d);
            ProxyController.getInstance().setProxyOverride(b.build(), Runnable::run, () -> { });
        } catch (Throwable ignore) {
            // WebView without the proxy feature: pages open as before
        }
    }

    private static boolean startLocal() {
        if (local != null && !local.isClosed()) return true;
        try {
            local = new ServerSocket();
            local.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 64);
            pool = new ThreadPoolExecutor(0, 96, 30, TimeUnit.SECONDS, new SynchronousQueue<>(), r -> {
                Thread t = new Thread(r, "addon-miniapp");
                t.setDaemon(true);
                return t;
            }, new ThreadPoolExecutor.AbortPolicy());
            Thread accept = new Thread(MiniAppNet::acceptLoop, "addon-miniapp-accept");
            accept.setDaemon(true);
            accept.start();
            return true;
        } catch (Throwable t) {
            local = null;
            return false;
        }
    }

    private static void acceptLoop() {
        ServerSocket ss = local;
        while (ss != null && !ss.isClosed()) {
            try {
                Socket c = ss.accept();
                try {
                    pool.execute(() -> serve(c));
                } catch (Throwable busy) {
                    closeQuietly(c);
                }
            } catch (Throwable t) {
                SystemClock.sleep(200);
            }
        }
    }

    /** One connection from WebView: CONNECT host:port for https and wss, or a plain http request. */
    private static void serve(Socket client) {
        Socket up = null;
        try {
            client.setSoTimeout(30_000);
            client.setTcpNoDelay(true);
            InputStream cin = client.getInputStream();
            OutputStream cout = client.getOutputStream();
            byte[] headBytes = readHead(cin);
            if (headBytes == null) return;
            String head = new String(headBytes, StandardCharsets.ISO_8859_1);
            int eol = head.indexOf("\r\n");
            String[] first = head.substring(0, eol).split(" ");
            if (first.length < 3) return;
            String method = first[0].toUpperCase(Locale.US);
            String host;
            int port;
            byte[] forward = null;
            if ("CONNECT".equals(method)) {
                String target = first[1];
                int colon = target.lastIndexOf(':');
                if (colon <= 0) return;
                host = target.substring(0, colon);
                port = Integer.parseInt(target.substring(colon + 1));
            } else {
                String url = first[1];
                if (!url.regionMatches(true, 0, "http://", 0, 7)) return;
                String rest = url.substring(7);
                int slash = rest.indexOf('/');
                String authority = slash < 0 ? rest : rest.substring(0, slash);
                String path = slash < 0 ? "/" : rest.substring(slash);
                int colon = authority.lastIndexOf(':');
                if (colon > 0 && authority.indexOf(']') < colon) {
                    host = authority.substring(0, colon);
                    port = Integer.parseInt(authority.substring(colon + 1));
                } else {
                    host = authority;
                    port = 80;
                }
                StringBuilder sb = new StringBuilder(first[0]).append(' ').append(path).append(' ').append(first[2]).append("\r\n");
                for (String line : head.substring(eol + 2).split("\r\n")) {
                    if (line.isEmpty()) continue;
                    String low = line.toLowerCase(Locale.US);
                    if (low.startsWith("proxy-connection:") || low.startsWith("connection:")
                            || low.startsWith("keep-alive:") || low.startsWith("proxy-authorization:")) continue;
                    sb.append(line).append("\r\n");
                }
                sb.append("Connection: close\r\n\r\n");
                forward = sb.toString().getBytes(StandardCharsets.ISO_8859_1);
            }
            if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
            if (host.isEmpty() || port < 1 || port > 65535 || !host.matches("[A-Za-z0-9.:_-]+")) {
                cout.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                return;
            }
            int server = chosen;
            if (server <= 0) {
                cout.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                return;
            }
            up = open(HOSTS[server], host, port);
            if (up == null) {
                cout.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                cout.flush();
                return;
            }
            OutputStream uout = up.getOutputStream();
            if (forward == null) {
                cout.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                cout.flush();
            } else {
                uout.write(forward);
                uout.flush();
            }
            client.setSoTimeout(0);
            up.setSoTimeout(0);
            if (forward != null && !head.toLowerCase(Locale.US).contains("\r\ntransfer-encoding:")) {
                // plain http: only this one request goes to this site, never a later one meant for another
                long len = 0;
                for (String line : head.split("\r\n")) {
                    if (line.regionMatches(true, 0, "content-length:", 0, 15)) len = Long.parseLong(line.substring(15).trim());
                }
                byte[] buf = new byte[8192];
                while (len > 0) {
                    int r = cin.read(buf, 0, (int) Math.min(buf.length, len));
                    if (r < 0) break;
                    uout.write(buf, 0, r);
                    len -= r;
                }
                uout.flush();
                copy(up, client);
                return;
            }
            final Socket u = up;
            Thread back = new Thread(() -> copy(u, client), "addon-miniapp-back");
            back.setDaemon(true);
            back.start();
            copy(client, up);
            back.join(130_000);
        } catch (Throwable ignore) {
        } finally {
            closeQuietly(up);
            closeQuietly(client);
        }
    }

    /** A TLS connection to the server, upgraded into a raw pipe to host:port. Null on any failure. */
    private static Socket open(String server, String host, int port) {
        Socket s = null;
        try {
            s = new Socket();
            s.connect(new InetSocketAddress(server, 443), 10_000);
            s.setSoTimeout(15_000);
            s.setTcpNoDelay(true);
            SSLSocket tls = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(s, server, 443, true);
            tls.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(server, tls.getSession())) {
                closeQuietly(tls);
                return null;
            }
            byte[] k = new byte[16];
            new SecureRandom().nextBytes(k);
            String req = "GET /t HTTP/1.1\r\nHost: " + server + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + android.util.Base64.encodeToString(k, android.util.Base64.NO_WRAP) + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\nAuthorization: Bearer " + AddonKeys.openrouterKey() + "\r\n"
                    + "X-Target: " + (host.indexOf(':') >= 0 ? "[" + host + "]" : host) + ":" + port + "\r\n\r\n";
            OutputStream o = tls.getOutputStream();
            o.write(req.getBytes(StandardCharsets.ISO_8859_1));
            o.flush();
            byte[] resp = readHead(tls.getInputStream());
            if (resp == null) {
                closeQuietly(tls);
                return null;
            }
            String status = new String(resp, StandardCharsets.ISO_8859_1);
            if (!status.startsWith("HTTP/1.1 101")) {
                closeQuietly(tls);
                return null;
            }
            s.setSoTimeout(0);
            return tls;
        } catch (Throwable t) {
            closeQuietly(s);
            return null;
        }
    }

    /** Reads up to the blank line after the headers, one byte at a time so nothing after it is taken. */
    private static byte[] readHead(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream(512);
        int last = 0; // the last four bytes read
        while (b.size() < 16_384) {
            int c = in.read();
            if (c < 0) return null;
            b.write(c);
            last = (last << 8) | c;
            if (last == 0x0D0A0D0A) return b.toByteArray();
        }
        return null;
    }

    private static void copy(Socket from, Socket to) {
        byte[] buf = new byte[16_384];
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (Throwable ignore) {
        } finally {
            try {
                if (to instanceof SSLSocket) to.close();
                else to.shutdownOutput();
            } catch (Throwable ignore) {
            }
        }
    }

    private static void closeQuietly(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Throwable ignore) {
        }
    }
}
