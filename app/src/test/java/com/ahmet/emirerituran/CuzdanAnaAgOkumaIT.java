package com.ahmet.emirerituran;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import org.json.JSONArray;
import org.junit.Test;

import java.math.BigInteger;

/**
 * v1.8.1 ANA AĞ SALT-OKUNUR doğrulama (MAINNET_RO=1 yoksa atlanır). HİÇBİR işlem yayınlanmaz: yalnız okuma çağrıları
 * (chainId, bakiye, nonce, baseFee, eth_estimateGas, genesis, blok özeti, getFeeForMessage, kira). Test tohumu "abandon×11 about"
 * (herkesçe bilinen, gerçek kullanıcı anahtarı değil). Trafik uygulamanın SOCKS yolundan (CuzdanAg) geçer; kutuda Tor olmadığından
 * yalnız-443 aktarıcı kullanılır. İmzalanan SOL mesajı yalnız ücret sorgusu için kodlanır, GÖNDERİLMEZ.
 */
public class CuzdanAnaAgOkumaIT {
    @Test public void anaAgOku() throws Exception {
        assumeTrue("1".equals(System.getenv("MAINNET_RO")));
        try (FakeSocks fs = new FakeSocks()) {
            fs.relay443 = true;
            byte[] seed = CuzdanKripto.seed(CuzdanCekirdekTest.ABANDON, "");
            // --- Ethereum L1 ---
            CuzdanEth.Client e = new CuzdanEth.Client(fs.port(), CuzdanServis.DEF_ETH);
            long chain = e.chainId(); assertEquals("RPC Ethereum ana ağı olmalı", 1L, chain); assertTrue(CuzdanEth.allowedChain(chain));
            byte[] ek = CuzdanKripto.derive(seed, CuzdanEth.PATH).key; String me = CuzdanAdres.ethFromPub(CuzdanKripto.pub(ek, false));
            BigInteger bal = e.balance(me), nonce = e.nonce(me), base = e.baseFee(), tip = e.tip();
            // estimateGas bakiyesiz test cüzdanında OutOfFunds verir (beklenen); bakiyeli herkese açık bir EOA ile salt-okunur kestirim
            BigInteger gas = e.estimateGas("0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045", "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", BigInteger.ONE);
            try { e.estimateGas(me, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", BigInteger.ONE); } catch (CuzdanAg.Hata expected) { System.out.println("ETH bakiyesiz kestirim reddi (beklenen): " + expected.getMessage()); }
            assertTrue(base.signum() > 0 && base.compareTo(CuzdanEth.MAX_FEE_PER_GAS) < 0);
            assertTrue(gas.compareTo(BigInteger.valueOf(21000)) >= 0 && gas.compareTo(BigInteger.valueOf(100000)) <= 0);
            BigInteger cappedTip = tip.min(BigInteger.valueOf(5_000_000_000L)), maxFee = base.multiply(BigInteger.valueOf(2)).add(cappedTip);
            BigInteger fee = maxFee.multiply(gas);
            assertNull("ETH ücreti tavanın altında", safe(() -> CuzdanTutar.feeCheck(CuzdanAdres.Coin.ETH, BigInteger.TEN.pow(18), fee)));
            System.out.println("ETH chainId=" + chain + " block-baseFee(gwei)=" + new java.math.BigDecimal(base).movePointLeft(9) + " tip(gwei)=" + new java.math.BigDecimal(tip).movePointLeft(9)
                    + " estimateGas=" + gas + " maxFee(gwei)=" + new java.math.BigDecimal(maxFee).movePointLeft(9) + " ücretÜstSınır(ETH)=" + new java.math.BigDecimal(fee).movePointLeft(18)
                    + " testCüzdanBakiye(wei)=" + bal + " nonce=" + nonce);
            // --- Solana mainnet-beta ---
            CuzdanSol.Client s = new CuzdanSol.Client(fs.port(), CuzdanServis.DEF_SOL);
            assertEquals(CuzdanSol.MAINNET_GENESIS, s.genesis()); s.requireMainnet();
            byte[] sk = CuzdanSol.derive(seed, CuzdanSol.PATH); String sa = CuzdanSol.address(CuzdanSol.pub(sk));
            long sbal = s.balance(sa), rent = s.rentMin(); byte[] bh = s.blockhash();
            byte[] to = CuzdanSol.pubOf("4wBqpZM9xaSheZzJSMawUKKwhdpChKbZ5eu5ky4Vigw");
            long sfee = s.feeFor(CuzdanSol.transferMessage(CuzdanSol.pub(sk), to, bh, 1_000_000L));
            assertTrue(sfee >= 5000 && sfee <= CuzdanTutar.feeCap(CuzdanAdres.Coin.SOL).longValue());
            assertTrue(rent > 0 && rent < 10_000_000L);
            JSONArray sigs = s.signatures(sa, 3);
            System.out.println("SOL genesis=" + CuzdanSol.MAINNET_GENESIS + " ücret(lamport)=" + sfee + " kiraMin(lamport)=" + rent + " testCüzdanBakiye(lamport)=" + sbal + " sonİmzaSayısı=" + sigs.length());
            assertEquals("tüm istekler SOCKS'tan ad ile, IP yok", 0, fs.ipRequests);
            System.out.println("SOCKS istekleri=" + fs.hosts.size() + " hepsi :443=" + fs.hosts.stream().allMatch(h -> h.endsWith(":443")));
            GizliCrypto.wipe(sk); GizliCrypto.wipe(ek);
        }
    }
    interface Th { String run() throws Exception; }
    static String safe(Th t) { try { return t.run(); } catch (Exception x) { return "HATA " + x.getMessage(); } }
}
