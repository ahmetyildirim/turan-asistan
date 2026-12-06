/*
 * Copyright (c) 2023 m2049r
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

// Turan Asistan 1.7.0: monerujo v4.1.7 kaynağından (Apache-2.0) uyarlandı — yalnız günlük (Timber) çağrıları boş deyime çevrildi ve ağ 1.7.0'da stagenet'e, 1.8.1'de ANA AĞA sabitlendi.
// JNI imzaları libmonerujo.so ile birebir aynı tutulmalıdır.
package com.m2049r.xmrwallet.model;

import java.util.List;


public class Coins {
    static {
        System.loadLibrary("monerujo");
    }

    private long handle;

    public Coins(long handle) {
        this.handle = handle;
    }

    public List<CoinsInfo> getAll(int accountIndex, boolean unspentOnly) {
        return refresh(accountIndex, unspentOnly);
    }

    private native List<CoinsInfo> refresh(int accountIndex, boolean unspentOnly);
}
