/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 *
 * CAPod's version is itself based on LSPosed/AndroidHiddenApiBypass
 * (https://github.com/LSPosed/AndroidHiddenApiBypass)
 * Copyright 2021 LSPosed. Licensed under the Apache License, Version 2.0.
 * See third_party/hiddenapibypass/NOTICE.
 *
 * Rewritten and cut down for this project, 2026.
 */
@file:Suppress("unused")

package io.github.xerootg.zunelauncher.earbuds.capod

import android.annotation.SuppressLint
import androidx.annotation.Keep
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.lang.reflect.Method

/**
 * Exempts class signature prefixes from Android's hidden-interface check, by calling the runtime's
 * own `VMRuntime.setHiddenApiExemptions`, which apps cannot reach directly.
 *
 * How: [sun.misc.Unsafe] reads the runtime's method array for VMRuntime and points a stub method
 * at each entry in turn, so calling the stub calls that method. The offsets come from mirror
 * classes laid out like the runtime's own, so no hidden field is ever looked up. Every step checks
 * what it reads against a sane range and throws instead of guessing, and the stub is always put
 * back.
 */
object HiddenApiBypass {
    @Keep
    private object InvokeStub {
        @JvmStatic
        fun invoke(vararg args: Any?): Any? = throw IllegalStateException("stub not pointed at a method")
    }

    /** Exempts [prefixes] (for example `Landroid/bluetooth/`); replaces any exemption set before. */
    // Unsafe is reached by reflection on purpose: it is the one way in that does not itself need
    // an exemption.
    @SuppressLint("DiscouragedPrivateApi")
    @Synchronized
    fun setExemptions(vararg prefixes: String) {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredMethod("getUnsafe").invoke(null)
        val unsafeClass = unsafe::class.java
        val objectFieldOffset = unsafeClass.getMethod("objectFieldOffset", java.lang.reflect.Field::class.java)
        val getLong = unsafeClass.getMethod("getLong", Any::class.java, Long::class.javaPrimitiveType)
        val putLong = unsafeClass.getMethod("putLong", Any::class.java, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType)
        val getInt = unsafeClass.getMethod("getInt", Long::class.javaPrimitiveType)
        fun offset(clazz: Class<*>, field: String) = objectFieldOffset.invoke(unsafe, clazz.getDeclaredField(field)) as Long

        val artMethodOff = offset(ArtMirror.Executable::class.java, "artMethod")
        val artFieldOrMethodOff = offset(ArtMirror.MethodHandle::class.java, "artFieldOrMethod")
        val methodsOff = offset(ArtMirror.Class::class.java, "methods")

        // The real field is public to apps; a mismatch means the runtime's layout has changed.
        val realArtMethodOff = offset(java.lang.reflect.Executable::class.java, "artMethod")
        check(artMethodOff == realArtMethodOff) { "the runtime's method layout has changed" }

        // Two neighbouring methods give the size of one runtime method entry, and where the
        // array's first entry sits.
        val mhA = MethodHandles.lookup().unreflect(NeverCall::class.java.getDeclaredMethod("a").apply { isAccessible = true })
        val mhB = MethodHandles.lookup().unreflect(NeverCall::class.java.getDeclaredMethod("b").apply { isAccessible = true })
        val aAddr = getLong.invoke(unsafe, mhA, artFieldOrMethodOff) as Long
        val bAddr = getLong.invoke(unsafe, mhB, artFieldOrMethodOff) as Long
        val artMethodSize = bAddr - aAddr
        check(artMethodSize in 16..256) { "method entry size $artMethodSize is out of range" }
        val ncMethods = getLong.invoke(unsafe, NeverCall::class.java, methodsOff) as Long
        val artMethodBias = aAddr - ncMethods - artMethodSize

        val vmMethods = getLong.invoke(unsafe, Class.forName("dalvik.system.VMRuntime"), methodsOff) as Long
        val numMethods = getInt.invoke(unsafe, vmMethods) as Int
        check(numMethods in 1..10000) { "method count $numMethods is out of range" }

        val stub: Method = InvokeStub::class.java.getDeclaredMethod("invoke", Array<Any?>::class.java)
        stub.isAccessible = true
        val originalArtMethod = getLong.invoke(unsafe, stub, artMethodOff) as Long

        var runtime: Any? = null
        var exempted = false
        try {
            for (i in 0 until numMethods) {
                putLong.invoke(unsafe, stub, artMethodOff, vmMethods + i * artMethodSize + artMethodBias)
                val params = stub.parameterTypes
                if (stub.name == "getRuntime" && params.isEmpty() && runtime == null) runtime = stub.invoke(null)
                if (stub.name == "setHiddenApiExemptions" && params.size == 1 && params[0] == Array<String>::class.java) {
                    checkNotNull(runtime) { "setHiddenApiExemptions came before getRuntime" }
                    stub.invoke(runtime, arrayOf(*prefixes) as Any)
                    exempted = true
                }
                if (runtime != null && exempted) break
            }
        } finally {
            putLong.invoke(unsafe, stub, artMethodOff, originalArtMethod)
        }
        check(runtime != null) { "VMRuntime.getRuntime not found" }
        check(exempted) { "VMRuntime.setHiddenApiExemptions not found" }
    }
}

/**
 * Classes with the same fields, in type and order, as the runtime's own, so [sun.misc.Unsafe]
 * gives the same offsets for them as for the real fields, which apps may not look up.
 */
@Keep
private object ArtMirror {
    @Keep
    open class AccessibleObject {
        private val override: Boolean = false
    }

    @Keep
    class Executable : AccessibleObject() {
        private val declaringClass: Any? = null
        private val declaringClassOfOverriddenMethod: Any? = null
        private val parameters: Array<Any>? = null
        @JvmField val artMethod: Long = 0
        private val accessFlags: Int = 0
    }

    @Keep
    class MethodHandle {
        private val type: MethodType? = null
        private val nominalType: MethodType? = null
        private val cachedSpreadInvoker: MethodHandle? = null
        private val handleKind: Int = 0
        @JvmField val artFieldOrMethod: Long = 0
    }

    @Keep
    class Class {
        private val classLoader: ClassLoader? = null
        private val componentType: Any? = null
        private val dexCache: Any? = null
        private val extData: Any? = null
        private val ifTable: Array<Any>? = null
        private val name: String? = null
        private val superClass: Any? = null
        private val vtable: Any? = null
        @JvmField val iFields: Long = 0
        @JvmField val methods: Long = 0
        @JvmField val sFields: Long = 0
        private val accessFlags: Int = 0
        private val classFlags: Int = 0
        private val classSize: Int = 0
        private val clinitThreadId: Int = 0
        private val dexClassDefIndex: Int = 0
        @Volatile private var dexTypeIndex: Int = 0
        private val numReferenceInstanceFields: Int = 0
        private val numReferenceStaticFields: Int = 0
        private val objectSize: Int = 0
        private val objectSizeAllocFastPath: Int = 0
        private val primitiveType: Int = 0
        private val referenceInstanceOffsets: Int = 0
        private val status: Int = 0
        private val copiedMethodsOffset: Short = 0
        private val virtualMethodsOffset: Short = 0
    }
}
