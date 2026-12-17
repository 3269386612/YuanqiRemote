package com.hjz.padremote;

import android.content.Context;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 手机端后台（音量键接管服务）发指令用的轻量 UDP 发送器。目标 IP 读取 prefs["ip"]。 */
final class Link {

    static final int PORT = 45678;
    private static final String PREFIX = "PADR:";
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static DatagramSocket sock;

    private Link() {
    }

    static void send(final Context ctx, final String cmd) {
        final Context app = ctx.getApplicationContext();
        EXEC.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String ip = app.getSharedPreferences("padremote", Context.MODE_PRIVATE)
                            .getString("ip", "").trim();
                    if (ip.isEmpty()) return;
                    synchronized (Link.class) {
                        if (sock == null || sock.isClosed()) {
                            sock = new DatagramSocket();
                            sock.setBroadcast(true);
                        }
                    }
                    byte[] b = (PREFIX + cmd).getBytes(StandardCharsets.UTF_8);
                    sock.send(new DatagramPacket(b, b.length, InetAddress.getByName(ip), PORT));
                } catch (Exception ignored) {
                }
            }
        });
    }
}
