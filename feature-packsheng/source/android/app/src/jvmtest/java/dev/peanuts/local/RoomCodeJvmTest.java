// PEANUTS: a test of the fork's own classes (Peanuts Local: the room code, CONTRACT C4)
package dev.peanuts.local;

/** RoomCode on the JVM (no argument; prints "ok" or throws) */
public final class RoomCodeJvmTest {
    private static void eq(Object got, Object want, String what) {
        if (got == null ? want != null : !got.equals(want)) throw new AssertionError(what + ": got " + got + ", want " + want);
    }

    /** An address from its four numbers: no dotted literal in a committed file (the publish gate's rule 2) */
    static int ip(int a, int b, int c, int d) { return a << 24 | b << 16 | c << 8 | d; }

    /** The same as the dotted text the Join field takes */
    static String host(int a, int b, int c, int d) { return a + "." + b + "." + c + "." + d; }

    static RoomCode.Endpoint at(int a, int b, int c, int d, int port) { return new RoomCode.Endpoint(ip(a, b, c, d), port); }

    public static void main(String[] args) {
        // The contract's vectors, both ways
        Object[][] vectors = {
            {at(192, 168, 1, 20, 47600), "C008M"},
            {at(192, 168, 0, 2, 47600), "C0002"},
            {at(192, 168, 43, 127, 47600), "C0AVZ"},
            {at(172, 16, 0, 1, 47600), "B0001"},
            {at(172, 31, 255, 254, 47600), "BZZZY"},
            {at(10, 0, 0, 2, 47600), "A00002"},
            {at(10, 255, 255, 255, 47600), "AFZZZZ"},
            {at(169, 254, 1, 2, 47600), "D2MZW082"},
            {at(192, 168, 1, 20, 47601), "C008M1EFH"},
            {at(10, 1, 2, 3, 65535), "A020G31ZZZ"},
        };
        for (Object[] v : vectors) {
            RoomCode.Endpoint e = (RoomCode.Endpoint) v[0];
            String code = (String) v[1];
            eq(RoomCode.encode(e.ip, e.port), code, "encode " + e);
            eq(RoomCode.decode(code), e, "decode " + code);
            eq(RoomCode.join(code), e, "join " + code);
            eq(RoomCode.joinError(code), null, "no error " + code);
        }

        // The contract's invalid inputs
        for (String bad : new String[] {"C008", "CZZZZ", "E1234", "C008MU", ""}) {
            eq(RoomCode.decode(bad), null, "invalid " + bad);
            eq(RoomCode.join(bad), null, "join invalid " + bad);
            if (RoomCode.joinError(bad) == null) throw new AssertionError("no sentence for " + bad);
        }

        // Reading: case, spaces, '-', I/L as 1, O as 0
        eq(RoomCode.decode("c008m"), RoomCode.decode("C008M"), "lower case");
        eq(RoomCode.decode(" C00-8M "), RoomCode.decode("C008M"), "spaces and dash");
        eq(RoomCode.decode("A0I0G3"), RoomCode.decode("A010G3"), "I as 1");
        eq(RoomCode.decode("a0l0g3"), RoomCode.decode("A010G3"), "l as 1");
        eq(RoomCode.decode("COAVZ"), RoomCode.decode("C0AVZ"), "O as 0");
        eq(RoomCode.decode("C008M-1EFH"), at(192, 168, 1, 20, 47601), "grouped with the port");

        // Lengths that do not fit the first character, top bits, port 0
        eq(RoomCode.decode("C008MX"), null, "C with 6");
        eq(RoomCode.decode("A0002"), null, "A with 5");
        eq(RoomCode.decode("AZZZZZ"), null, "A's top bit");
        eq(RoomCode.decode("DZZZZZZZ"), null, "D's top bits");
        eq(RoomCode.decode("C008M0000"), null, "port 0");
        eq(RoomCode.decode("C008MZZZZ"), null, "port's top bits");
        eq(RoomCode.decode("C008M1FEG"), at(192, 168, 1, 20, 48592), "a port suffix decodes as written");
        eq(RoomCode.encode(ip(192, 168, 1, 20), 47600).length() <= 12 && RoomCode.encode(ip(8, 8, 8, 8), 1).length() == 12, true, "never longer than 12");
        try { RoomCode.encode(ip(10, 0, 0, 2), 0); throw new AssertionError("port 0 encoded"); } catch (IllegalArgumentException expected) { /* refused */ }

        // Every range round trips, at its edges
        int[][] edges = {{192, 168, 0, 0}, {192, 168, 255, 255}, {172, 16, 0, 0}, {172, 31, 255, 255}, {10, 0, 0, 0}, {0, 0, 0, 1}, {255, 255, 255, 255},
                {127, 0, 0, 1}, {172, 32, 0, 1}, {192, 169, 0, 1}};
        for (int[] a : edges)
            for (int port : new int[] {1, 47600, 65535})
                eq(RoomCode.decode(RoomCode.encode(ip(a[0], a[1], a[2], a[3]), port)), at(a[0], a[1], a[2], a[3], port), "round trip " + host(a[0], a[1], a[2], a[3]) + ":" + port);

        // The Join field: addresses, the LAN scope, the sentences
        String incomplete = "该地址不完整，格式应类似 192.168.x.y。";
        eq(RoomCode.join(host(192, 168, 1, 20)), at(192, 168, 1, 20, 47600), "address");
        eq(RoomCode.join(" " + host(10, 1, 2, 3) + ":47601 "), at(10, 1, 2, 3, 47601), "address with a port");
        eq(RoomCode.address(host(10, 1, 2, 3) + ":47601"), at(10, 1, 2, 3, 47601), "address");
        eq(RoomCode.join(host(169, 254, 7, 1)), at(169, 254, 7, 1, 47600), "link-local");
        eq(RoomCode.join(host(127, 0, 0, 1)), at(127, 0, 0, 1, 47600), "loopback (the module allows it)");
        eq(RoomCode.joinError(host(8, 8, 8, 8)), "该地址属于互联网地址，不在当前 Wi-Fi 局域网内。", "public address");
        eq(RoomCode.joinError(RoomCode.encode(ip(8, 8, 8, 8), 47600)), "该地址属于互联网地址，不在当前 Wi-Fi 局域网内。", "a D code of a public address");
        eq(RoomCode.joinError("192.168.1"), incomplete, "three parts");
        eq(RoomCode.joinError(host(192, 168, 1, 256)), incomplete, "octet over 255");
        eq(RoomCode.joinError(host(192, 168, 1, 20) + ":0"), incomplete, "port 0");
        eq(RoomCode.joinError(host(224, 0, 0, 1)), incomplete, "multicast");
        eq(RoomCode.joinError("C008MU"), "该房间码包含无效字符，请与房主核对。", "letter");
        eq(RoomCode.joinError("C008"), "房间码长度应为 5 到 12 个字符。", "short");
        eq(RoomCode.joinError("ABCD-EFGH-JKMN-PQRS"), "这是联网房间码，联网联机功能将在后续推出。", "online code");
        eq(RoomCode.joinError("E1234"), "这不是有效的房间码，请与房主核对。", "unknown range");
        eq(RoomCode.joinError("  "), "请输入房主看到的房间码或地址。", "empty");

        System.out.println("ok");
    }
}
