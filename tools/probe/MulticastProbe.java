import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.SocketTimeoutException;
import java.util.TreeSet;

/**
 * Joins one multicast group on the TV and reports what arrives, the way the Zap7 app's MulticastDataSource joins.
 * Runs on the TV as the adb shell user; tools/probe/probe.sh compiles, pushes and starts it.
 */
public final class MulticastProbe {
    public static void main(String[] args) throws Exception {
        InetAddress group = InetAddress.getByName(args[0]);
        int port = Integer.parseInt(args[1]);
        long seconds = Long.parseLong(args[2]);
        MulticastSocket socket = new MulticastSocket(null);
        socket.setReuseAddress(true);
        socket.setReceiveBufferSize(2 * 1024 * 1024);
        socket.setSoTimeout(500);
        socket.bind(new InetSocketAddress(group, port));
        socket.joinGroup(group);
        System.out.println("joined " + group.getHostAddress() + ":" + port + " rcvbuf=" + socket.getReceiveBufferSize());
        byte[] buffer = new byte[65536];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        long start = System.nanoTime();
        long end = start + seconds * 1_000_000_000L;
        long bytes = 0;
        long datagrams = 0;
        long firstMs = -1;
        long badSync = 0;
        TreeSet<Integer> sizes = new TreeSet<>();
        TreeSet<Integer> pids = new TreeSet<>();
        while (System.nanoTime() < end) {
            try {
                socket.receive(packet);
            } catch (SocketTimeoutException waiting) {
                continue;
            }
            if (firstMs < 0) firstMs = (System.nanoTime() - start) / 1_000_000;
            datagrams++;
            bytes += packet.getLength();
            sizes.add(packet.getLength());
            for (int offset = 0; offset + 188 <= packet.getLength(); offset += 188) {
                if (buffer[offset] != 0x47) {
                    badSync++;
                    continue;
                }
                pids.add(((buffer[offset + 1] & 0x1f) << 8) | (buffer[offset + 2] & 0xff));
            }
        }
        socket.leaveGroup(group);
        socket.close();
        System.out.printf("datagrams=%d bytes=%d mbit_s=%.2f first_ms=%d sizes=%s ts_bad_sync=%d pids=%s%n",
                datagrams, bytes, bytes * 8.0 / seconds / 1e6, firstMs, sizes, badSync, pids);
    }
}
