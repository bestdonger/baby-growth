package com.family.babygrowth

import com.family.babygrowth.data.sync.QiniuPresets
import com.family.babygrowth.data.sync.S3SigV4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime

class S3SigV4Test {

    @Test
    fun qiniuObjectUrlBuildsCleanPathStyleUrl() {
        val ep = QiniuPresets.byId("cn-east-1").endpoint
        assertEquals("https://s3.cn-east-1.qiniucs.com", ep)
        assertEquals(
            "https://s3.cn-east-1.qiniucs.com/my-bucket/baby-growth/sync-meta.json",
            S3SigV4.buildObjectUrl(ep, "my-bucket", "baby-growth", "sync-meta.json"),
        )
        assertEquals(
            "https://s3.cn-east-1.qiniucs.com/my-bucket",
            S3SigV4.buildObjectUrl(ep, "my-bucket", "", ""),
        )
    }

    @Test
    fun sigV4ProducesStandardAuthorizationHeaderAndDeterministicSignature() {
        val fixedTime = ZonedDateTime.of(2026, 11, 30, 12, 0, 0, 0, ZoneOffset.UTC)
        val body = """{"hello":"qiniu"}""".toByteArray(Charsets.UTF_8)
        val sha = S3SigV4.sha256Hex(body)

        val headers = S3SigV4.signHeaders(
            method = "PUT",
            url = "https://s3.cn-east-1.qiniucs.com/baby-bucket/baby-growth/sync-meta.json",
            region = "cn-east-1",
            accessKey = "TEST_AK",
            secretKey = "TEST_SK",
            payloadSha256Hex = sha,
            nowUtc = fixedTime,
        )

        assertEquals("s3.cn-east-1.qiniucs.com", headers["Host"])
        assertEquals("20261130T120000Z", headers["x-amz-date"])
        assertEquals(sha, headers["x-amz-content-sha256"])

        val auth = headers["Authorization"]!!
        assertTrue(auth.startsWith("AWS4-HMAC-SHA256 Credential=TEST_AK/20261130/cn-east-1/s3/aws4_request, SignedHeaders=host;x-amz-content-sha256;x-amz-date, Signature="))
        val sigHex = auth.substringAfter("Signature=")
        assertEquals(64, sigHex.length)
        assertTrue(sigHex.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun listObjectsV2ParsesKeysEtagsAndContinuationToken() {
        val xml = """
            <ListBucketResult>
              <IsTruncated>true</IsTruncated>
              <NextContinuationToken>tok+1/2=3</NextContinuationToken>
              <Contents>
                <Key>baby-growth/heads-v2/phone-a.json</Key>
                <ETag>&quot;etag-a&quot;</ETag>
              </Contents>
              <Contents>
                <Key>baby-growth/heads-v2/phone-b.json</Key>
                <ETag>"etag-b"</ETag>
              </Contents>
            </ListBucketResult>
        """.trimIndent()
        val page = S3SigV4.parseListObjectsV2(xml)
        assertEquals(2, page.entries.size)
        assertEquals("baby-growth/heads-v2/phone-a.json", page.entries[0].key)
        assertEquals("\"etag-a\"", page.entries[0].etag)
        assertEquals("tok+1/2=3", page.nextContinuationToken)

        val pagedUrl = S3SigV4.buildListObjectsV2Url(
            endpoint = "https://s3.cn-north-1.qiniucs.com",
            bucket = "my-bucket",
            prefix = "baby-growth",
            subPrefix = "photos",
            continuationToken = "tok+1/2=3",
        )
        assertTrue(pagedUrl.contains("list-type=2"))
        assertTrue(pagedUrl.contains("prefix=baby-growth%2Fphotos%2F"))
        assertTrue(pagedUrl.contains("continuation-token=tok%2B1%2F2%3D3"))
    }

    @Test
    fun listObjectsV2ParsesLastModifiedTimestampsAndHttpDateHeader() {
        val xml = """
            <ListBucketResult>
              <IsTruncated>false</IsTruncated>
              <Contents>
                <Key>baby-growth/photos/a.jpg</Key>
                <ETag>"etag-1"</ETag>
                <LastModified>2026-12-01T10:15:30.123Z</LastModified>
              </Contents>
              <Contents>
                <Key>baby-growth/photos/b.jpg</Key>
                <ETag>"etag-2"</ETag>
                <LastModified>2026-12-01T10:15:30Z</LastModified>
              </Contents>
              <Contents>
                <Key>baby-growth/photos/c.jpg</Key>
                <ETag>"etag-3"</ETag>
                <LastModified>not-a-timestamp</LastModified>
              </Contents>
              <Contents>
                <Key>baby-growth/photos/d.jpg</Key>
                <ETag>"etag-4"</ETag>
              </Contents>
            </ListBucketResult>
        """.trimIndent()
        val page = S3SigV4.parseListObjectsV2(xml)
        assertTrue(page.isValidListResult)
        assertEquals(4, page.entries.size)
        assertEquals(Instant.parse("2026-12-01T10:15:30.123Z"), page.entries[0].lastModified)
        assertEquals(Instant.parse("2026-12-01T10:15:30Z"), page.entries[1].lastModified)
        assertNull(page.entries[2].lastModified)
        assertNull(page.entries[3].lastModified)
        assertEquals("\"etag-1\"", page.entries[0].etag)

        // 缺少 IsTruncated 或非 ListBucketResult 的畸形响应不能被判定为有效分页结果
        val malformedNoTruncated = S3SigV4.parseListObjectsV2("<ListBucketResult><Contents><Key>a</Key></Contents></ListBucketResult>")
        assertTrue(!malformedNoTruncated.isValidListResult)
        val malformedErrorXml = S3SigV4.parseListObjectsV2("<Error><Code>InternalError</Code></Error>")
        assertTrue(!malformedErrorXml.isValidListResult)

        val httpDate = S3SigV4.parseHttpDateOrNull("Wed, 02 Dec 2026 12:00:00 GMT")
        assertEquals(Instant.parse("2026-12-02T12:00:00Z"), httpDate)
        assertNull(S3SigV4.parseHttpDateOrNull("invalid-date"))
    }
}
