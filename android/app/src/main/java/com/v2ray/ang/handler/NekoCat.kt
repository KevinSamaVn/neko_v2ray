package com.v2ray.ang.handler

/** The pixel cat the website draws for an account; the same seed gives the same cat here. */
object NekoCat {
    const val WIDTH = 15
    const val HEIGHT = 14

    private val CAT = listOf(
        ".k.........k.", "kFk.......kFk", "kPFk.....kFPk", "kFFFkkkkkFFFk", "kFFFFFFFFFFFk", "kFFFFFFFFFFFk",
        "kFEEFFFFFEEFk", "kFEwFFFFFEwFk", "kbbFFFnFFFbbk", "kFFFmFmFmFFFk", ".kFFFmFmFFFk.", "..kkkkkkkkk.."
    )
    private const val BLACK_FUR = 0x3a3346
    private val FUR = listOf(
        0xf5a35b to 0xc8702e, 0x9aa3b5 to 0x6b7385, 0xfff6ea to 0xe0cdb4, BLACK_FUR to 0x211c2a, 0xf2d7a6 to 0xc9a66d,
        0xc98a5a to 0x8f5a36, 0xb9c8ff to 0x8091d6, 0xffb3cf to 0xd97aa0, 0xe8e0d0 to 0xff9a4d
    )
    private val EYES = listOf(0x2e8a4a, 0x2a7fd4, 0xd48a12, 0x8a4fd0, 0xd0405f)
    private val BACKGROUND = listOf(0xffe6a8, 0xcdeeff, 0xffd6e6, 0xd9f5c9, 0xe6dcff, 0xffe0cc)

    private val STRIPES = listOf(4 to 5, 4 to 7, 5 to 6, 4 to 3, 4 to 9)
    private val MUZZLE = listOf(8 to 5, 8 to 7, 9 to 5, 9 to 7, 10 to 6)
    private val ACCESSORIES = mapOf(
        1 to mapOf('A' to listOf(1 to 5, 1 to 7, 2 to 5, 2 to 7), 'B' to listOf(2 to 6)),
        2 to mapOf('G' to listOf(1 to 6, 2 to 6, 1 to 7)),
        3 to mapOf('Q' to listOf(1 to 4, 1 to 6, 1 to 8, 2 to 4, 2 to 5, 2 to 6, 2 to 7, 2 to 8)),
    )

    /** The colours (ARGB) of the picture, row by row. */
    fun draw(seed: String): IntArray {
        var x = 0x811c9dc5.toInt()
        seed.ifEmpty { "neko" }.forEach { x = (x xor it.code) * 16777619 }
        fun pick(count: Int): Int {
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            return (x.toUInt().toLong() * count shr 32).toInt()
        }

        val (fur, dark) = FUR[pick(FUR.size)]
        val eye = EYES[pick(EYES.size)]
        val background = BACKGROUND[pick(BACKGROUND.size)]
        val pattern = pick(4)
        val accessory = pick(4)

        val grid = CAT.map(String::toCharArray)
        when (pattern) {
            1 -> STRIPES.forEach { (row, column) -> grid[row][column] = 'D' }
            2 -> for (row in 4..8) for (column in 1..4) if (grid[row][column] == 'F') grid[row][column] = 'D'
            3 -> MUZZLE.forEach { (row, column) -> grid[row][column] = 'w' }
        }
        ACCESSORIES[accessory]?.forEach { (colour, cells) -> cells.forEach { (row, column) -> grid[row][column] = colour } }

        val isBlack = fur == BLACK_FUR
        val colours = mapOf(
            'k' to 0x2a1830, 'F' to fur, 'D' to dark, 'P' to 0xff9cc2, 'E' to if (isBlack) 0xffd44a else eye, 'w' to 0xffffff,
            'b' to 0xff9cc2, 'n' to 0xff6f9a, 'm' to if (isBlack) 0xffe6f0 else 0x5a2030, 'A' to 0xff6f9a, 'B' to 0xe0477f,
            'G' to 0x5fc26a, 'Q' to 0xffd44a
        )
        return IntArray(WIDTH * HEIGHT) { at ->
            val cell = grid.getOrNull(at / WIDTH - 2)?.getOrNull(at % WIDTH - 1) ?: '.'
            (colours[cell] ?: background) or 0xff000000.toInt()
        }
    }
}
