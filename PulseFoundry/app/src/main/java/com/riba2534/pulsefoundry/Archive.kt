package com.riba2534.pulsefoundry

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

data class Mesh(val name: String, val vertices: Int, val indices: Int, val lo: P, val hi: P,
                val data: ByteArray, val offset: Int)
class Archive(input: InputStream) {
    val pads: List<Pad>
    val meshes: List<Mesh>

    init {
        val data=GZIPInputStream(input).use { it.readBytes() }
        val b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        require(b.int==0x32304650)
        fun point()=P(b.float,b.float,b.float)
        pads=List(5) { Pad(it,point(),b.float,b.float) }
        meshes=List(b.int) {
            val name=String(ByteArray(16).also { b.get(it) },Charsets.US_ASCII).trimEnd('\u0000')
            val n=b.int
            val m=b.int
            val mesh=Mesh(name,n,m,point(),point(),data,b.position())
            require(n>0 && m>0 && m%3==0)
            b.position(b.position()+n*48+m*4)
            mesh
        }
        require(!b.hasRemaining())
    }
}
