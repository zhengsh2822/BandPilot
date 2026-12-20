package io.bandpilot.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** root 身份判定：各种 root 管理器的 id 输出都按 uid=0 识别，uid=1000/2000 不能误判。 */
class RootProbeTest {

    @Test
    fun hasRootUid_acceptsMagiskKernelSuAndAPatchFormats() {
        assertTrue(hasRootUid("uid=0(root) gid=0(root) groups=0(root) context=u:r:su:s0"))
        assertTrue(hasRootUid("uid=0(root) gid=0(root) groups=0(root) context=u:r:ksu:s0"))
        assertTrue(hasRootUid("uid=0(root) gid=0(root) groups=0(root) context=u:r:apatch:s0"))
        assertTrue(hasRootUid("uid=0 gid=0"))
        assertTrue(hasRootUid("  uid=0(root)\n"))
    }

    @Test
    fun hasRootUid_rejectsNonRootAndLookalikes() {
        assertFalse(hasRootUid("uid=2000(shell) gid=2000(shell) groups=2000(shell)"))
        assertFalse(hasRootUid("uid=10000(u0_a100) gid=10000(u0_a100)"))
        assertFalse(hasRootUid("myuid=0(root)"))
        assertFalse(hasRootUid("uid=00(root)"))
        assertFalse(hasRootUid(""))
        assertFalse(hasRootUid("Permission denied"))
    }
}
