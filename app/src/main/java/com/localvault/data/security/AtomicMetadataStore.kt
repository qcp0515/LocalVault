package com.localvault.data.security

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AtomicMetadataStore @Inject constructor(
    @param:ApplicationContext context: Context,
) : MetadataStore {
    private val file = AtomicFile(File(context.noBackupFilesDir, "vault-envelope.bin"))
    // AtomicFile can restore a previous file after an interrupted write.
    override fun exists(): Boolean = file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()
    override fun read(): ByteArray = file.openRead().use { input ->
        require(input.channel.size() in 1..MAX_SIZE.toLong()) { "Invalid metadata size" }
        input.readBytes().also { require(it.size <= MAX_SIZE) }
    }
    override fun write(bytes: ByteArray) {
        require(bytes.size in 1..MAX_SIZE)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: Throwable) {
            file.failWrite(stream)
            throw failure
        }
    }
    companion object { private const val MAX_SIZE = 4096 }
}
