package com.family.babygrowth

import com.family.babygrowth.data.sync.S3SigV4
import com.family.babygrowth.data.update.ApkGateOutcome
import com.family.babygrowth.data.update.ApkIdentityMetadata
import com.family.babygrowth.data.update.ApkInstallGate
import com.family.babygrowth.data.update.ApkMetadataReader
import com.family.babygrowth.data.update.ApkVerificationFailureKind
import com.family.babygrowth.data.update.ApkVerificationResult
import com.family.babygrowth.data.update.AppReleaseManifest
import com.family.babygrowth.data.update.AppUpdatePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class AppUpdateVerificationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val pkg = "com.family.babygrowth"
    private val signerA = "262c2242983e7789954a367673d667ef1abe2f3d4a4c74485b4b6926f6f05ba0"
    private val signerB = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

    private fun sampleManifest(versionCode: Int = 17, sha256: String = signerB): AppReleaseManifest =
        AppReleaseManifest(
            versionCode = versionCode,
            versionName = "3.5",
            apkKey = "releases/baby-growth-v3.5-c$versionCode.apk",
            sha256 = sha256,
            sizeBytes = 1024L,
        )

    @Test
    fun verifyApkIdentityAcceptsExactMatchAndOrderIndependentSignerSet() {
        val installed = ApkIdentityMetadata(pkg, 16L, setOf(signerA.uppercase(), signerB))
        val archive = ApkIdentityMetadata(pkg, 17L, setOf(signerB, signerA))
        val res = AppUpdatePolicy.verifyApkIdentity(pkg, installed, archive, sampleManifest(17))
        assertEquals(ApkVerificationResult.Verified, res)
    }

    @Test
    fun verifyApkIdentityRejectsPackageVersionSignerAndMetadataFailures() {
        val installed = ApkIdentityMetadata(pkg, 16L, setOf(signerA))
        val manifest = sampleManifest(17)

        // 异包名
        val wrongPkg = AppUpdatePolicy.verifyApkIdentity(
            pkg, installed, ApkIdentityMetadata("com.evil.app", 17L, setOf(signerA)), manifest,
        )
        assertEquals(ApkVerificationFailureKind.PACKAGE_MISMATCH, (wrongPkg as ApkVerificationResult.Rejected).kind)

        // 同版本 / 降级
        val sameVer = AppUpdatePolicy.verifyApkIdentity(
            pkg, installed, ApkIdentityMetadata(pkg, 16L, setOf(signerA)), sampleManifest(16),
        )
        assertEquals(ApkVerificationFailureKind.VERSION_MISMATCH, (sameVer as ApkVerificationResult.Rejected).kind)

        // 与 manifest 版本不符
        val offerMismatch = AppUpdatePolicy.verifyApkIdentity(
            pkg, installed, ApkIdentityMetadata(pkg, 18L, setOf(signerA)), manifest,
        )
        assertEquals(ApkVerificationFailureKind.VERSION_MISMATCH, (offerMismatch as ApkVerificationResult.Rejected).kind)

        // 高 32 位 longVersionCode 差异（major version code 不同）
        val highBitVersion = (1L shl 32) or 17L
        val highBitMismatch = AppUpdatePolicy.verifyApkIdentity(
            pkg, installed, ApkIdentityMetadata(pkg, highBitVersion, setOf(signerA)), manifest,
        )
        assertEquals(ApkVerificationFailureKind.VERSION_MISMATCH, (highBitMismatch as ApkVerificationResult.Rejected).kind)

        // 空签名 / 异签名 / 签名子集
        val unsigned = AppUpdatePolicy.verifyApkIdentity(
            pkg, installed, ApkIdentityMetadata(pkg, 17L, emptySet()), manifest,
        )
        assertEquals(ApkVerificationFailureKind.SIGNER_MISMATCH, (unsigned as ApkVerificationResult.Rejected).kind)

        val diffSigner = AppUpdatePolicy.verifyApkIdentity(
            pkg, installed, ApkIdentityMetadata(pkg, 17L, setOf(signerB)), manifest,
        )
        assertEquals(ApkVerificationFailureKind.SIGNER_MISMATCH, (diffSigner as ApkVerificationResult.Rejected).kind)

        val multiInstalled = ApkIdentityMetadata(pkg, 16L, setOf(signerA, signerB))
        val subsetSigner = AppUpdatePolicy.verifyApkIdentity(
            pkg, multiInstalled, ApkIdentityMetadata(pkg, 17L, setOf(signerA)), manifest,
        )
        assertEquals(ApkVerificationFailureKind.SIGNER_MISMATCH, (subsetSigner as ApkVerificationResult.Rejected).kind)

        // 归档损坏 / 无法读取
        val unreadable = AppUpdatePolicy.verifyApkIdentity(pkg, installed, null, manifest)
        assertEquals(ApkVerificationFailureKind.UNREADABLE_ARCHIVE, (unreadable as ApkVerificationResult.Rejected).kind)
    }

    @Test
    fun installGateVerifiesCachedApkAndRejectsMatchingShaWithWrongIdentity() = runBlocking {
        val dir = tempFolder.newFolder("updates_cached")
        val content = "fake-apk-bytes-v3.5".toByteArray()
        val sha = S3SigV4.sha256Hex(content)
        val manifest = sampleManifest(17, sha)
        val downloadCalls = AtomicInteger(0)
        // 缓存 SHA 匹配但签名不一致 -> 必须立即拒绝并删除缓存，不触发下载也不放行
        val badGate = ApkInstallGate(
            updatesDir = dir,
            metadataReader = fakeReader(
                installed = ApkIdentityMetadata(pkg, 16L, setOf(signerA)),
                archive = ApkIdentityMetadata(pkg, 17L, setOf(signerB)),
            ),
        )
        val cachedFile = badGate.targetApkFile(manifest)!!.apply { writeBytes(content) }
        val badRes = badGate.acquireVerifiedApk(manifest) { downloadCalls.incrementAndGet() }
        assertTrue(badRes is ApkGateOutcome.Rejected)
        assertEquals(ApkVerificationFailureKind.SIGNER_MISMATCH, (badRes as ApkGateOutcome.Rejected).kind)
        assertEquals(0, downloadCalls.get())
        assertFalse("脏缓存应被立即删除", cachedFile.exists())

        // 缓存 SHA 匹配且身份/签名一致 -> 复用缓存秒装
        cachedFile.writeBytes(content)
        val goodGate = ApkInstallGate(
            updatesDir = dir,
            metadataReader = fakeReader(
                installed = ApkIdentityMetadata(pkg, 16L, setOf(signerA)),
                archive = ApkIdentityMetadata(pkg, 17L, setOf(signerA)),
            ),
        )
        val goodRes = goodGate.acquireVerifiedApk(manifest) { downloadCalls.incrementAndGet() }
        assertTrue(goodRes is ApkGateOutcome.Ready)
        assertEquals(0, downloadCalls.get())
        assertTrue(cachedFile.exists())
    }

    @Test
    fun installGateRejectsBadShaFailedPromotionAndCleansUpOnCancel() = runBlocking {
        val dir = tempFolder.newFolder("updates_download")
        val goodBytes = "valid-apk-payload".toByteArray()
        val manifest = sampleManifest(17, S3SigV4.sha256Hex(goodBytes))
        val reader = fakeReader(
            installed = ApkIdentityMetadata(pkg, 16L, setOf(signerA)),
            archive = ApkIdentityMetadata(pkg, 17L, setOf(signerA)),
        )

        // 1. 下载包 SHA 不匹配 -> 拒绝且不留残留
        val gate = ApkInstallGate(dir, reader)
        val shaFail = gate.acquireVerifiedApk(manifest) { staging -> staging.writeBytes("corrupted".toByteArray()) }
        assertEquals(ApkVerificationFailureKind.SHA_MISMATCH, (shaFail as ApkGateOutcome.Rejected).kind)
        assertEquals(0, dir.listFiles()?.size ?: 0)

        // 2. 替换目标文件失败 -> 拒绝且不留残留
        val failPromoteGate = ApkInstallGate(dir, reader, promoteFile = { _, _ -> false })
        val promoFail = failPromoteGate.acquireVerifiedApk(manifest) { staging -> staging.writeBytes(goodBytes) }
        assertEquals(ApkVerificationFailureKind.PROMOTION_FAILED, (promoFail as ApkGateOutcome.Rejected).kind)
        assertEquals(0, dir.listFiles()?.size ?: 0)

        // 3. 协程取消 -> 清理暂存文件并重抛 CancellationException
        var caughtCancel = false
        try {
            gate.acquireVerifiedApk(manifest) { staging ->
                staging.writeBytes("partial".toByteArray())
                throw CancellationException("user cancelled")
            }
        } catch (_: CancellationException) {
            caughtCancel = true
        }
        assertTrue(caughtCancel)
        assertEquals(0, dir.listFiles()?.size ?: 0)

        // 4. 在归档身份校验阶段被取消 -> 不得替换目标文件，且清理暂存文件
        var cancelDuringVerifyCaught = false
        var promoted = false
        val jobHolder = arrayOfNulls<kotlinx.coroutines.Job>(1)
        val verifyingGate = ApkInstallGate(
            updatesDir = dir,
            metadataReader = object : ApkMetadataReader {
                override val expectedPackageName: String = pkg
                override fun readInstalled(): ApkIdentityMetadata = ApkIdentityMetadata(pkg, 16L, setOf(signerA))
                override fun readArchive(apkFile: File): ApkIdentityMetadata {
                    jobHolder[0]?.cancel(CancellationException("cancel during verify"))
                    return ApkIdentityMetadata(pkg, 17L, setOf(signerA))
                }
            },
            promoteFile = { _, _ ->
                promoted = true
                true
            },
        )
        val j = async {
            verifyingGate.acquireVerifiedApk(manifest) { staging -> staging.writeBytes(goodBytes) }
        }
        jobHolder[0] = j
        try {
            j.await()
        } catch (_: CancellationException) {
            cancelDuringVerifyCaught = true
        }
        assertTrue(cancelDuringVerifyCaught)
        assertFalse(promoted)
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    @Test
    fun concurrentRequestsSerializeAndProduceSingleVerifiedApk() = runBlocking {
        val dir = tempFolder.newFolder("updates_concurrent")
        val goodBytes = "concurrent-apk-payload".toByteArray()
        val manifest = sampleManifest(17, S3SigV4.sha256Hex(goodBytes))
        val downloadCount = AtomicInteger(0)
        val gate = ApkInstallGate(
            updatesDir = dir,
            metadataReader = fakeReader(
                installed = ApkIdentityMetadata(pkg, 16L, setOf(signerA)),
                archive = ApkIdentityMetadata(pkg, 17L, setOf(signerA)),
            ),
        )

        val d1 = async {
            gate.acquireVerifiedApk(manifest) { staging ->
                downloadCount.incrementAndGet()
                delay(50)
                staging.writeBytes(goodBytes)
            }
        }
        val d2 = async {
            gate.acquireVerifiedApk(manifest) { staging ->
                downloadCount.incrementAndGet()
                delay(50)
                staging.writeBytes(goodBytes)
            }
        }
        val r1 = d1.await()
        val r2 = d2.await()
        assertTrue(r1 is ApkGateOutcome.Ready)
        assertTrue(r2 is ApkGateOutcome.Ready)
        assertEquals(1, downloadCount.get())
        val remaining = dir.listFiles()?.map { it.name }.orEmpty()
        assertEquals(listOf(gate.targetApkFile(manifest)!!.name), remaining)
    }

    @Test
    fun findVerifiedCachedApkValidatesHashAndSignerAndCleansStaleFiles() = runBlocking {
        val dir = tempFolder.newFolder("updates_cached_probe")
        val goodBytes = "verified-cached-apk".toByteArray()
        val manifest = sampleManifest(18, S3SigV4.sha256Hex(goodBytes))
        val goodGate = ApkInstallGate(
            updatesDir = dir,
            metadataReader = fakeReader(
                installed = ApkIdentityMetadata(pkg, 17L, setOf(signerA)),
                archive = ApkIdentityMetadata(pkg, 18L, setOf(signerA)),
            ),
        )
        val target = goodGate.targetApkFile(manifest)!!
        val stale = File(dir, "baby-growth-v3.4-c17.apk")
        target.writeBytes(goodBytes)
        stale.writeBytes("old".toByteArray())

        // cleanupOthers = true 应在同一互斥锁内完成校验与旧包清理
        val found = goodGate.findVerifiedCachedApk(manifest, cleanupOthers = true)
        assertEquals(target, found)
        assertTrue(target.exists())
        assertFalse(stale.exists())

        // ReadyAppUpdate.matches 必须按 versionCode + apkKey + sha256 全量匹配
        val ready = com.family.babygrowth.data.update.ReadyAppUpdate(manifest, target)
        assertTrue(ready.matches(manifest))
        assertFalse(ready.matches(manifest.copy(sha256 = "f".repeat(64))))

        // 篡改内容导致 SHA-256 不匹配 -> 返回 null 并自动删除坏包
        target.writeBytes("corrupted".toByteArray())
        assertEquals(null, goodGate.findVerifiedCachedApk(manifest))
        assertFalse(target.exists())

        // 签名不匹配 -> 返回 null 并自动删除
        target.writeBytes(goodBytes)
        val badSignerGate = ApkInstallGate(
            updatesDir = dir,
            metadataReader = fakeReader(
                installed = ApkIdentityMetadata(pkg, 17L, setOf(signerA)),
                archive = ApkIdentityMetadata(pkg, 18L, setOf(signerB)),
            ),
        )
        assertEquals(null, badSignerGate.findVerifiedCachedApk(manifest))
        assertFalse(target.exists())
    }

    private fun fakeReader(
        installed: ApkIdentityMetadata?,
        archive: ApkIdentityMetadata?,
    ): ApkMetadataReader = object : ApkMetadataReader {
        override val expectedPackageName: String = pkg
        override fun readInstalled(): ApkIdentityMetadata? = installed
        override fun readArchive(apkFile: File): ApkIdentityMetadata? {
            assertTrue("读取归档时暂存文件必须带 .apk 后缀", apkFile.name.endsWith(".apk"))
            return archive
        }
    }
}
