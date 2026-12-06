package org.protrack.perf.result

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

class FileHashTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var a: Path
    private lateinit var b: Path

    @BeforeEach
    fun files() {
        a = Files.writeString(dir.resolve("a"), "abc")
        b = Files.writeString(dir.resolve("b"), "def")
    }

    @Test
    fun `hash of one file is the SHA-256 of its bytes`() {
        assertThat(FileHash.sha256(a)).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    }

    @Test
    fun `several files are hashed as one stream in the given order`() {
        assertThat(FileHash.sha256(a, b)).isEqualTo("bef57ec7f53a6d40beb640a780a639c83bc29ac8a9816f1fc6c5c6dcd93c4721")
        assertThat(FileHash.sha256(b, a)).isEqualTo("2e52528c8e9ff9c4e3a08e48974d3b3eb424212ff15e11e88567f72098fd2b13")
    }

    @Test
    fun `missing file and empty argument list are errors`() {
        assertThatThrownBy { FileHash.sha256(dir.resolve("missing")) }.isInstanceOf(NoSuchFileException::class.java)
        assertThatThrownBy { FileHash.sha256() }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
