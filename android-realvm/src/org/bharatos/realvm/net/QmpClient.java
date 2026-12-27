package org.bharatos.realvm.net;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Real QEMU Machine Protocol (QMP) JSON client over TCP.
 * Supports qmp_capabilities, query-status, stop, cont, system_reset, system_powerdown, quit.
 */
public final class QmpClient {
    public String execute(String host, int port, String command) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 4000);
            s.setSoTimeout(4000);
            BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            OutputStream out = s.getOutputStream();

            // Greeting
            String greet = br.readLine();
            if (greet == null) throw new IllegalStateException("No QMP greeting");

            // Negotiate capabilities
            out.write("{\"execute\":\"qmp_capabilities\"}\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            readReturnLine(br);

            // Actual command
            String req = new JSONObject().put("execute", command).toString() + "\n";
            out.write(req.getBytes(StandardCharsets.UTF_8));
            out.flush();
            try {
                return readReturnLine(br);
            } catch (Exception e) {
                if ("quit".equals(command)) {
                    return "{\"return\":{},\"note\":\"QEMU exited immediately on quit\"}";
                }
                throw e;
            }
        }
    }

    private String readReturnLine(BufferedReader br) throws Exception {
        for (int i = 0; i < 12; i++) {
            String line = br.readLine();
            if (line == null) break;
            if (line.contains("\"return\"") || line.contains("\"error\"")) return line;
        }
        return "{}";
    }
}
