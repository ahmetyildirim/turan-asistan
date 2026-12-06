package com.ahmet.emirerituran;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * v1.7.0 yerel BTC regtest: bitcoind 28.1 + Fulcrum 2.1.4 (Electrum). İki cüzdan arasında gönder/al, tüm Electrum trafiği sahte Tor SOCKS'tan.
 * BTCCLI="bitcoin-cli -datadir=..." yoksa atlanır.
 */
public class CuzdanBtcRegtestIT {
    static String cli(String args) throws Exception {
        Process p = new ProcessBuilder(("" + System.getenv("BTCCLI") + " " + args).trim().split(" +")).redirectErrorStream(true).start();
        StringBuilder sb = new StringBuilder(); try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) { String l; while ((l = r.readLine()) != null) sb.append(l); }
        assertEquals(sb.toString(), 0, p.waitFor()); return sb.toString().trim();
    }
    @Test public void gonderAl() throws Exception {
        assumeTrue(System.getenv("BTCCLI") != null);
        String url = "tcp://localhost:50001", miner = cli("-rpcwallet=miner getnewaddress");
        try (FakeSocks fs = new FakeSocks(); CuzdanBdk a = new CuzdanBdk(CuzdanKripto.mnemonic(GizliCrypto.rand(16)), "regtest"); CuzdanBdk b = new CuzdanBdk(CuzdanKripto.mnemonic(GizliCrypto.rand(16)), "regtest")) {
            String aAddr = a.address(0), bAddr = b.address(3);
            cli("-rpcwallet=miner sendtoaddress " + aAddr + " 1.0"); cli("generatetoaddress 1 " + miner); Thread.sleep(2500);
            a.sync(url, fs.port());
            assertEquals(100_000_000L, a.balanceSat()); assertEquals(100_000_000L, a.confirmedSat());
            long fee = a.estimateFeeSatVb(url, fs.port(), 2); assertTrue(fee >= 1 && fee <= 1000);
            CuzdanBdk.Prepared p = a.prepare(bAddr, 30_000_000L, 2);
            assertTrue("ücret önizlemesi", p.feeSat > 0 && p.feeSat < 2000);
            String txid = a.signAndBroadcast(p, url, fs.port()); assertTrue(txid.matches("[0-9a-f]{64}"));
            cli("generatetoaddress 2 " + miner); Thread.sleep(2500);
            b.sync(url, fs.port()); a.sync(url, fs.port());
            assertEquals(30_000_000L, b.balanceSat());
            assertEquals(100_000_000L - 30_000_000L - p.feeSat, a.balanceSat());
            assertEquals(2, a.confirmations(txid)); assertEquals(2, b.confirmations(txid));
            assertEquals(0, fs.ipRequests); assertTrue(fs.hosts.stream().allMatch(h -> h.equals("localhost:50001")));
            System.out.println("BTC REGTEST OK txid=" + txid + " fee=" + p.feeSat + " socks_baglanti=" + fs.hosts.size());
        }
    }
}
