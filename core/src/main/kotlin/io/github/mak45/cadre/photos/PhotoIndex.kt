package io.github.mak45.cadre.photos

import java.io.File
import java.util.Random

/**
 * Liste des photos trouvées, rangée de façon compacte : le dossier n'est stocké qu'une fois,
 * chaque photo ne coûte que son nom. 20 000 photos tiennent ainsi dans environ 1 Mo.
 */
class PhotoIndex private constructor(
    private val folders: List<File>,
    private val folderOf: IntArray,
    private val names: Array<String>,
    /** Images présentes mais que cet appareil ne sait pas lire (HEIC avant Android 9). */
    val unreadable: Int,
) {
    val size: Int get() = names.size

    fun file(position: Int): File = File(folders[folderOf[position]], names[position])

    /** Vrai s'il y a au moins une photo dans [folder] ou ses sous-dossiers. */
    fun hasPhotosIn(root: File, folder: String): Boolean = folders.any { isInside(it, root, folder) }

    /** Positions des photos situées dans [folder] ou ses sous-dossiers, dans l'ordre d'affichage. */
    fun order(root: File, folder: String, shuffle: Boolean, seed: Long): IntArray {
        val kept = folders.map { isInside(it, root, folder) }
        val order = IntArray(size)
        var count = 0
        for (i in 0 until size) if (kept[folderOf[i]]) order[count++] = i
        val result = order.copyOf(count)
        if (shuffle) {
            val random = Random(seed)
            for (i in count - 1 downTo 1) {
                val j = random.nextInt(i + 1)
                val swap = result[i]
                result[i] = result[j]
                result[j] = swap
            }
        }
        return result
    }

    private fun isInside(directory: File, root: File, folder: String): Boolean {
        val base = File(root, folder).path
        return folder.isEmpty() || directory.path == base || directory.path.startsWith("$base/")
    }

    /** Dossiers qui contiennent des photos, relatifs à [root], triés. */
    fun folderNames(root: File): List<String> =
        folders.map { it.path.removePrefix(root.path).trim('/') }.filter { it.isNotEmpty() }.sorted()

    companion object {
        val EMPTY = PhotoIndex(emptyList(), IntArray(0), emptyArray(), 0)

        private val IMAGES = setOf("jpg", "jpeg", "png", "webp")
        private val HEIF = setOf("heic", "heif")
        private val SKIPPED = setOf("android", "lost.dir", "system volume information", "\$recycle.bin")
        private const val MAX_PHOTOS = 50_000
        private const val MAX_DEPTH = 12

        /** Parcourt [root]. Les photos sont rangées par dossier puis par nom. */
        fun scan(root: File, readsHeif: Boolean): PhotoIndex {
            val folders = ArrayList<File>()
            val folderOf = ArrayList<Int>()
            val names = ArrayList<String>()
            var unreadable = 0

            fun visit(directory: File, depth: Int) {
                val entries = directory.list() ?: return
                entries.sortWith(String.CASE_INSENSITIVE_ORDER)
                var folder = -1
                val children = ArrayList<File>()
                for (name in entries) {
                    if (name.startsWith(".")) continue // fichiers cachés, dont les « ._photo.jpg » créés par macOS
                    val extension = name.substringAfterLast('.', "").lowercase()
                    if (extension in HEIF && !readsHeif) {
                        unreadable++
                    } else if (extension in IMAGES || extension in HEIF) {
                        // Pas de vérification « est-ce un fichier ? » : un accès par photo serait lent sur carte SD.
                        if (names.size >= MAX_PHOTOS) continue
                        if (folder < 0) {
                            folder = folders.size
                            folders += directory
                        }
                        folderOf += folder
                        names += name
                    } else if (depth < MAX_DEPTH && name.lowercase() !in SKIPPED) {
                        val child = File(directory, name)
                        if (child.isDirectory) children += child
                    }
                }
                children.forEach { visit(it, depth + 1) }
            }

            visit(root, 0)
            return PhotoIndex(folders, folderOf.toIntArray(), names.toTypedArray(), unreadable)
        }
    }
}
