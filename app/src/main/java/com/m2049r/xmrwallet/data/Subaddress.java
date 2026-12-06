// Turan Asistan 1.7.0: libmonerujo.so (monerujo v4.1.7, Apache-2.0) JNI_OnLoad için gereken asgari yer tutucu.
package com.m2049r.xmrwallet.data;
import java.util.regex.Pattern;
public class Subaddress {
    public static final Pattern DEFAULT_LABEL_FORMATTER = Pattern.compile("^[0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]{2}:[0-9]{2}:[0-9]{2}$");
    public final int accountIndex, addressIndex; public final String address, label;
    public Subaddress(int accountIndex, int addressIndex, String address, String label) { this.accountIndex = accountIndex; this.addressIndex = addressIndex; this.address = address; this.label = label; }
    private long amount; public void setAmount(long a) { amount = a; } public long getAmount() { return amount; }
    public String getAddress() { return address; }
    public String getLabel() { return label; }
}
