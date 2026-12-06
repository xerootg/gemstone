/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 * Based on LSPosed/AndroidHiddenApiBypass, Copyright 2021 LSPosed, Apache License 2.0
 * (see third_party/hiddenapibypass/NOTICE).
 */
package io.github.xerootg.zunelauncher.earbuds.capod;

import androidx.annotation.Keep;

/**
 * Two methods that sit next to each other in the runtime's method array, for {@link HiddenApiBypass}
 * to measure one entry by. Plain Java, so no companion or bridge method lands between them.
 */
@Keep
class NeverCall {
    private static void a() { throw new RuntimeException(); }
    private static void b() { throw new RuntimeException(); }
}
