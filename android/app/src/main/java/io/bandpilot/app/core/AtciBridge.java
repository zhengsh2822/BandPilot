package io.bandpilot.app.core;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 由 root 通过 app_process 启动的小桥：连接 MediaTek 的 /dev/socket/rild-atci，
 * 发送「大端 4 字节长度 + AT 命令 + CR」，把回显原样打印到 stdout。
 *
 * 用法（由 AtBackend 生成，命令经 Base64 传递以避免 shell 引号问题）：
 *   CLASSPATH=/data/app/.../base.apk app_process /system/bin io.bandpilot.app.core.AtciBridge <base64(cmd)>
 *
 * 只依赖 Android Framework，不依赖本 App 的其他类，root 启动时能独立加载。
 */
public final class AtciBridge {
    private static final String NODE = "/dev/socket/rild-atci";
    private static final int TIMEOUT_MS = 3500;

    private AtciBridge() {}

    public static void main(String[] args) {
        if (args == null || args.length < 1) return;
        final String command;
        try {
            command = new String(Base64.getDecoder().decode(args[0]), StandardCharsets.ISO_8859_1);
        } catch (Throwable t) {
            return;
        }
        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress(NODE, LocalSocketAddress.Namespace.FILESYSTEM));
            socket.setSoTimeout(TIMEOUT_MS);
            byte[] bytes = (command + "\r").getBytes(StandardCharsets.ISO_8859_1);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.writeInt(bytes.length);
            out.write(bytes);
            out.flush();

            InputStream in = socket.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            long deadline = System.currentTimeMillis() + TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                int count;
                try {
                    count = in.read(chunk);
                } catch (SocketTimeoutException timeout) {
                    break;
                }
                if (count <= 0) break;
                buffer.write(chunk, 0, count);
                if (hasFinalResult(buffer.toString("ISO-8859-1"))) break;
            }
            System.out.print(buffer.toString("ISO-8859-1"));
            System.out.flush();
        } catch (Throwable ignored) {
            // 由 AtBackend 将空回显记为 ATCI 无应答，不影响其他串口通道。
        }
    }

    private static boolean hasFinalResult(String reply) {
        for (String raw : reply.split("[\\r\\n]+")) {
            String line = raw.trim();
            if (line.equals("OK") || line.equals("ERROR")
                    || line.startsWith("+CME ERROR") || line.startsWith("+CMS ERROR")) {
                return true;
            }
        }
        return false;
    }
}
