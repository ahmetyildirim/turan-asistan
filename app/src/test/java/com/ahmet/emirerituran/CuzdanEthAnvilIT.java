package com.ahmet.emirerituran;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import java.math.BigInteger;

/**
 * v1.7.0/v1.8.1 yerel anvil (--chain-id 1: ana ağ zincir kimliği, YEREL, gerçek para yok): gerçek düğüm bizim imzaladığımız EIP-1559 işlemleri kabul ediyor mu?
 * Gönderme ve alma, iki cüzdan arasında; tüm RPC trafiği sahte Tor SOCKS vekilinden geçer. ANVIL=http://127.0.0.1:8545 yoksa atlanır.
 */
public class CuzdanEthAnvilIT {
    static final byte[] ANVIL0 = GizliCrypto.unhex("ac0974bec39a17e36ba4a6b4d238ff944bacb478cbed5efcae784d7bf4f2ff80");
    @Test public void gonderAl() throws Exception {
        String url = System.getenv("ANVIL"); assumeTrue(url != null);
        try (FakeSocks fs = new FakeSocks()) {
            CuzdanEth.Client c = new CuzdanEth.Client(fs.port(), url);
            assertEquals(CuzdanEth.MAINNET, c.chainId());
            byte[] mine = CuzdanKripto.derive(CuzdanKripto.seed(CuzdanKripto.mnemonic(GizliCrypto.rand(16)), ""), CuzdanEth.PATH).key;
            String me = CuzdanAdres.ethFromPub(CuzdanKripto.pub(mine, false)), a0 = CuzdanAdres.ethFromPub(CuzdanKripto.pub(ANVIL0, false));
            assertEquals("0xf39Fd6e51aad88F6F4ce6aB8827279cffFb92266", a0);
            // 1) cüzdan A (anvil hesabı) → bizim yeni cüzdanımız: 1 ETH
            CuzdanEth.Tx t = new CuzdanEth.Tx(); t.chainId = CuzdanEth.MAINNET; t.nonce = c.nonce(a0); t.tip = c.tip(); t.maxFee = c.gasPrice().multiply(BigInteger.valueOf(2)).add(t.tip);
            t.gas = BigInteger.valueOf(21000); t.value = BigInteger.TEN.pow(18); t.to = me;
            CuzdanEth.Signed s = CuzdanEth.sign(t, ANVIL0);
            assertEquals(s.hash, c.send(s.raw));
            assertTrue(c.confirmations(s.hash) >= 1);
            assertEquals(BigInteger.TEN.pow(18), c.balance(me));
            // 2) bizim cüzdan → A: 0.4 ETH (alma + gönderme)
            CuzdanEth.Tx u = new CuzdanEth.Tx(); u.chainId = CuzdanEth.MAINNET; u.nonce = c.nonce(me); u.tip = c.tip(); u.maxFee = c.gasPrice().multiply(BigInteger.valueOf(2)).add(u.tip);
            u.gas = BigInteger.valueOf(21000); u.value = new BigInteger("400000000000000000"); u.to = a0;
            CuzdanEth.Signed s2 = CuzdanEth.sign(u, mine);
            assertEquals(s2.hash, c.send(s2.raw));
            assertTrue(c.confirmations(s2.hash) >= 1);
            BigInteger left = c.balance(me);
            assertTrue(left.compareTo(new BigInteger("600000000000000000")) < 0 && left.compareTo(new BigInteger("590000000000000000")) > 0);
            assertEquals("tüm istekler SOCKS'tan, IP ile istek yok", 0, fs.ipRequests); assertTrue(fs.hosts.size() >= 8);
            System.out.println("ANVIL OK tx1=" + s.hash + " tx2=" + s2.hash + " kalan=" + left + " socks_istek=" + fs.hosts.size());
        }
    }
}
