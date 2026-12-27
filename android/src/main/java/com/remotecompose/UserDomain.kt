package com.remotecompose

import ee.schimke.composeai.rcplayer.protocol.RcHostNames

/** The domain host-settable variables are declared in, which an app's names leave out. */
internal object UserDomain {
    private val prefix = RcHostNames.userName("")

    /** `USER:title` → `title`; names in other domains are left alone. */
    fun unqualify(name: String): String = name.removePrefix(prefix)
}
