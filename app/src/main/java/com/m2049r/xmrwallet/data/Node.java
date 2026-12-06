// Turan Asistan 1.7.0: libmonerujo.so (monerujo v4.1.7, Apache-2.0) JNI_OnLoad için gereken asgari yer tutucu.
package com.m2049r.xmrwallet.data;
public class Node {
    private final String address, username, password;
    public Node(String address, String username, String password) { this.address = address; this.username = username; this.password = password; }
    public com.m2049r.xmrwallet.model.NetworkType getNetworkType() { return com.m2049r.xmrwallet.model.NetworkType.NetworkType_Stagenet; }
    public String getAddress() { return address; }
    public String getUsername() { return username; }
    public String getPassword() { return password; }
}
