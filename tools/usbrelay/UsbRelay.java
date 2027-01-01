import java.io.*;
import java.net.*;

/** Bench only. Runs on the phone and carries the stand-in dash's packets over USB when Wi-Fi can't.
 *  UDP 12000 (control) and 12005 (video) on loopback <-> TCP 12099, which "adb reverse" takes to the computer. */
public class UsbRelay {
    public static void main(String[] args) throws Exception {
        InetAddress lo = InetAddress.getByName("127.0.0.1");
        Socket tcp = new Socket(lo, 12099); tcp.setTcpNoDelay(true);
        DataOutputStream out = new DataOutputStream(tcp.getOutputStream());
        DataInputStream in = new DataInputStream(tcp.getInputStream());
        DatagramSocket ctl = new DatagramSocket(12000, lo), vid = new DatagramSocket(12005, lo);
        up(ctl, 0, out); up(vid, 1, out);
        while (true) {
            in.readUnsignedByte(); byte[] d = new byte[in.readUnsignedShort()]; in.readFully(d);
            ctl.send(new DatagramPacket(d, d.length, lo, 2002));
        }
    }
    static void up(DatagramSocket s, int kind, DataOutputStream out) {
        new Thread(() -> { byte[] b = new byte[65535]; try { while (true) {
            DatagramPacket p = new DatagramPacket(b, b.length); s.receive(p);
            synchronized (out) { out.writeByte(kind); out.writeShort(p.getLength()); out.write(b, 0, p.getLength()); out.flush(); }
        } } catch (IOException e) { System.exit(0); } }).start();
    }
}
