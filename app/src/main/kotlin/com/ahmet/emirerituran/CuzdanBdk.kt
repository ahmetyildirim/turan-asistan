package com.ahmet.emirerituran

import org.bitcoindevkit.Address
import org.bitcoindevkit.Amount
import org.bitcoindevkit.ChainPosition
import org.bitcoindevkit.Descriptor
import org.bitcoindevkit.DescriptorSecretKey
import org.bitcoindevkit.ElectrumClient
import org.bitcoindevkit.FeeRate
import org.bitcoindevkit.KeychainKind
import org.bitcoindevkit.Mnemonic
import org.bitcoindevkit.Network
import org.bitcoindevkit.NetworkKind
import org.bitcoindevkit.Persister
import org.bitcoindevkit.Psbt
import org.bitcoindevkit.TxBuilder
import org.bitcoindevkit.Wallet

/**
 * v1.7.0 gizli cüzdan — Bitcoin (YALNIZ TESTNET/SIGNET/REGTEST). BDK 3.1.1 için Java'dan çağrılabilir ince sarmalayıcı.
 * - BIP84 (wpkh, yerel segwit), m/84'/1'/0'/{0,1}/i. Ana ağ (Network.BITCOIN) bu dosyada hiç geçmez: derlemeden çıkarılmış.
 * - Cüzdan veritabanı yok (bellek içi): adresler/geçmiş diske şifresiz yazılmaz; açılışta Electrum'dan yeniden taranır.
 * - Electrum yalnız Tor SOCKS5 (127.0.0.1:port) üzerinden; port yoksa bağlanılmaz. Anahtar/seed/adres günlüğe yazılmaz.
 */
class CuzdanBdk(mnemonic: String, net: String) : AutoCloseable {
    class Prepared internal constructor(internal val psbt: Psbt, @JvmField val feeSat: Long, @JvmField val amountSat: Long)
    class Hist(@JvmField val txid: String, @JvmField val sentSat: Long, @JvmField val receivedSat: Long, @JvmField val height: Int, @JvmField val confirmations: Int)

    private val network: Network = network(net)
    private val wallet: Wallet
    private val persister = Persister.newInMemory()

    init {
        val m = Mnemonic.fromString(mnemonic)
        val key = DescriptorSecretKey(NetworkKind.TEST, m, "")
        val ext = Descriptor.newBip84(key, KeychainKind.EXTERNAL, NetworkKind.TEST)
        val chg = Descriptor.newBip84(key, KeychainKind.INTERNAL, NetworkKind.TEST)
        wallet = Wallet(ext, chg, network, persister, 25u)
        m.close(); key.close()
    }

    /** Dış (alma) zincirinde index'teki adres; kişi başına taze adres için index ilerletilir ve şifreli metada tutulur. */
    fun address(index: Int): String {
        require(index in 0..100000) { "dizin" }
        wallet.revealAddressesTo(KeychainKind.EXTERNAL, index.toUInt())
        return wallet.peekAddress(KeychainKind.EXTERNAL, index.toUInt()).address.toString()
    }

    private fun client(electrumUrl: String, socksPort: Int): ElectrumClient {
        val why = urlError(electrumUrl); require(why == null) { why!! }
        require(socksPort in 1..65535) { "Tor hazır değil" }
        return ElectrumClient(electrumUrl, "127.0.0.1:$socksPort", 1u, 60u, true)
    }

    /** Tam tarama (stopGap 25). Yalnız kullanıcı başlattığında veya Karartma izin verdiğinde çağrılır (CuzdanKapi). */
    fun sync(electrumUrl: String, socksPort: Int) {
        client(electrumUrl, socksPort).use { c ->
            val req = wallet.startFullScan().build()
            wallet.applyUpdate(c.fullScan(req, 25uL, 10uL, true))
            // Boşluk sınırının ötesinde açıklanmış (kişilere verilmiş) adresler de taransın
            wallet.applyUpdate(c.sync(wallet.startSyncWithRevealedSpks().build(), 10uL, true))
        }
    }

    fun balanceSat(): Long = wallet.balance().total.toSat().toLong()
    fun confirmedSat(): Long = wallet.balance().confirmed.toSat().toLong()
    fun tipHeight(): Int = wallet.latestCheckpoint().height.toInt()

    /** sat/vB ücret tahmini (hedef blok); sunucu -1 dönerse 1 sat/vB tabanı. Üst sınır 1000. */
    fun estimateFeeSatVb(electrumUrl: String, socksPort: Int, targetBlocks: Int): Long {
        client(electrumUrl, socksPort).use { c ->
            val btcPerKb = c.estimateFee(targetBlocks.coerceIn(1, 25).toULong())
            val v = if (btcPerKb <= 0 || btcPerKb.isNaN()) 1L else Math.ceil(btcPerKb * 1e8 / 1000.0).toLong()
            return v.coerceIn(1L, 1000L)
        }
    }

    /** Gönderim taslağı (imzasız): ücret önizlemesi için. Adres ağ ve sağlama toplamı denetimi CuzdanAdres + BDK ile çift. */
    fun prepare(to: String, amountSat: Long, feeSatVb: Long): Prepared {
        val chk = CuzdanAdres.check(CuzdanAdres.Coin.BTC, to, netName())
        require(chk.ok) { chk.hata ?: "adres" }
        require(amountSat >= 546) { "Tutar toz sınırının (546 sat) altında" }
        require(feeSatVb in 1..1000) { "Ücret oranı 1–1000 sat/vB olmalı" }
        val addr = Address(to, network)
        require(addr.isValidForNetwork(network)) { "Adres bu ağa ait değil" }
        val psbt = TxBuilder().addRecipient(addr.scriptPubkey(), Amount.fromSat(amountSat.toULong()))
            .feeRate(FeeRate.fromSatPerVb(feeSatVb.toULong())).finish(wallet)
        return Prepared(psbt, psbt.fee().toLong(), amountSat)
    }

    /** İmzala ve Tor üzerinden yayınla; txid döner. */
    fun signAndBroadcast(p: Prepared, electrumUrl: String, socksPort: Int): String {
        require(wallet.sign(p.psbt, null)) { "İmzalanamadı" }
        val tx = p.psbt.extractTx()
        client(electrumUrl, socksPort).use { c -> return c.transactionBroadcast(tx).toString() }
    }

    fun history(): List<Hist> {
        val tip = tipHeight()
        return wallet.transactions().map { ct ->
            val sr = wallet.sentAndReceived(ct.transaction)
            val h = when (val pos = ct.chainPosition) { is ChainPosition.Confirmed -> pos.confirmationBlockTime.blockId.height.toInt(); else -> 0 }
            Hist(ct.transaction.computeTxid().toString(), sr.sent.toSat().toLong(), sr.received.toSat().toLong(), h, if (h > 0) tip - h + 1 else 0)
        }
    }

    fun confirmations(txid: String): Int = history().firstOrNull { it.txid == txid }?.confirmations ?: -1

    private fun netName(): String = when (network) { Network.REGTEST -> "regtest"; Network.SIGNET -> "signet"; Network.TESTNET4 -> "testnet4"; else -> "testnet" }

    override fun close() { wallet.close(); persister.close() }

    companion object {
        /** Yalnız test ağları. "mainnet"/"bitcoin" ya da başka her şey reddedilir. */
        @JvmStatic fun network(net: String): Network = when (net) {
            "testnet" -> Network.TESTNET; "testnet4" -> Network.TESTNET4; "signet" -> Network.SIGNET; "regtest" -> Network.REGTEST
            else -> throw IllegalArgumentException("Bu sürüm yalnız test ağı (testnet/signet)")
        }
        private val URL = Regex("^(ssl|tcp)://([a-z0-9.-]{1,253}):([0-9]{1,5})$")
        /** Electrum adresi: ssl:// her ana makine; tcp:// yalnız .onion (Tor uçtan uca şifreler) veya yerel test. null = geçerli. */
        @JvmStatic fun urlError(u: String): String? {
            val m = URL.matchEntire(u) ?: return "Electrum adresi ssl://ad:port veya tcp://ad.onion:port olmalı"
            val (scheme, host, port) = m.destructured
            if (port.toInt() !in 1..65535) return "Port geçersiz"
            if (host.startsWith(".") || host.endsWith(".") || host.contains("..")) return "Ana makine adı geçersiz"
            if (scheme == "tcp" && !host.endsWith(".onion") && !CuzdanAg.isLocalTest(host)) return "Şifresiz tcp:// yalnız .onion düğümler için"
            return null
        }
    }
}
