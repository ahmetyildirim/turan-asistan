// Turan Asistan 1.7.0: libmonerujo.so (monerujo v4.1.7, Apache-2.0) JNI_OnLoad için gereken asgari yer tutucu.
package com.m2049r.xmrwallet.data;
import com.m2049r.xmrwallet.model.PendingTransaction;
/** Tek alıcılı gönderim verisi (Turan yalnız tek alıcı kullanır). */
public class TxData {
    private final String destination; private final long amount; private final int mixin; private final PendingTransaction.Priority priority;
    public TxData(String destination, long amount, int mixin, PendingTransaction.Priority priority) { this.destination = destination; this.amount = amount; this.mixin = mixin; this.priority = priority; }
    public String getDestination() { return destination; }
    public String[] getDestinations() { return new String[]{destination}; }
    public long getAmount() { return amount; }
    public long[] getAmounts() { return new long[]{amount}; }
    public int getMixin() { return mixin; }
    public PendingTransaction.Priority getPriority() { return priority; }
    public int[] getSubaddresses() { return null; }
    public long getPocketChangeAmount() { return 0; }
}
