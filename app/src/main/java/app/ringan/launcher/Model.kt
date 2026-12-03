package app.ringan.launcher

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

// Ukuran folder: sel yang dipakai (sc x sr) dan isi ikon (gc x gr)
class FolderSize(val id: String, val sc: Int, val sr: Int, val gc: Int, val gr: Int, val label: String)

object FolderSizes {
    val all = listOf(
        FolderSize("1x1", 1, 1, 3, 3, "1×1 · mini 3×3"),
        FolderSize("2x1", 2, 1, 4, 1, "2×1 · 4 ikon sebaris"),
        FolderSize("3x1", 3, 1, 6, 1, "3×1 · 6 ikon sebaris"),
        FolderSize("2x2", 2, 2, 3, 3, "2×2 · isi 3×3"),
        FolderSize("3x3", 3, 3, 5, 5, "3×3 · isi 5×5")
    )

    fun get(id: String): FolderSize = all.firstOrNull { it.id == id } ?: all[0]
}

// Isi halaman: app, folder, atau widget foto
class Item(val type: Int, val id: String) {
    var name: String = ""
    var keys: MutableList<String> = ArrayList()
    var size: String = "1x1"

    fun spanC(cols: Int): Int {
        if (type == WIDGET) return cols
        if (type == FOLDER) return min(FolderSizes.get(size).sc, cols)
        return 1
    }

    fun spanR(rows: Int): Int {
        if (type == WIDGET) return min(2, rows)
        if (type == FOLDER) return min(FolderSizes.get(size).sr, rows)
        return 1
    }

    companion object {
        const val APP = 0
        const val FOLDER = 1
        const val WIDGET = 2
    }
}

// Posisi item di grid
class Slot(val item: Item, val col: Int, val row: Int, val spanC: Int, val spanR: Int)

// Tata letak layar utama: halaman, dock, dan app yang disembunyikan dari layar utama
class Tata {
    var pages: MutableList<MutableList<Item>> = ArrayList()
    var dock: MutableList<String> = ArrayList()
    var removed: MutableSet<String> = HashSet()

    private fun bebas(used: Array<BooleanArray>, r: Int, c: Int, sr: Int, sc: Int): Boolean {
        for (i in r until r + sr) {
            for (j in c until c + sc) {
                if (used[i][j]) return false
            }
        }
        return true
    }

    // Susun item ke grid (first-fit, mendukung item besar). Hasil: slot + jumlah item yang muat
    fun flow(items: List<Item>, cols: Int, rows: Int): Pair<List<Slot>, Int> {
        val out = ArrayList<Slot>()
        val used = Array(rows) { BooleanArray(cols) }
        var n = 0
        for (item in items) {
            val sc = item.spanC(cols)
            val sr = item.spanR(rows)
            var found = false
            var r = 0
            while (!found && r + sr <= rows) {
                var c = 0
                while (!found && c + sc <= cols) {
                    if (bebas(used, r, c, sr, sc)) {
                        for (i in r until r + sr) {
                            for (j in c until c + sc) used[i][j] = true
                        }
                        out.add(Slot(item, c, r, sc, sr))
                        found = true
                    }
                    c++
                }
                r++
            }
            if (!found) break
            n++
        }
        return Pair(out, n)
    }

    // Item yang tidak muat di satu halaman dipindah ke halaman berikutnya
    fun normalize(cols: Int, rows: Int) {
        var p = 0
        while (p < pages.size) {
            val items = pages[p]
            val n = flow(items, cols, rows).second
            if (n > 0 && n < items.size) {
                val over = ArrayList<Item>(items.subList(n, items.size))
                while (items.size > n) items.removeAt(items.size - 1)
                if (p + 1 >= pages.size) pages.add(ArrayList())
                pages[p + 1].addAll(0, over)
            }
            p++
        }
    }

    fun placedKeys(): Set<String> {
        val s = HashSet<String>()
        s.addAll(dock)
        for (pg in pages) {
            for (item in pg) {
                if (item.type == Item.APP) {
                    s.add(item.id)
                } else if (item.type == Item.FOLDER) {
                    s.addAll(item.keys)
                }
            }
        }
        return s
    }

    // Hapus app dari mana pun (halaman, folder, dock)
    fun removeKey(key: String) {
        dock.remove(key)
        for (pg in pages) {
            val it2 = pg.iterator()
            while (it2.hasNext()) {
                val item = it2.next()
                if (item.type == Item.APP && item.id == key) {
                    it2.remove()
                } else if (item.type == Item.FOLDER) {
                    item.keys.remove(key)
                }
            }
        }
        cleanFolders()
    }

    // Folder kosong dihapus, folder berisi 1 app jadi app biasa
    fun cleanFolders() {
        for (pg in pages) {
            var i = 0
            while (i < pg.size) {
                val item = pg[i]
                if (item.type == Item.FOLDER) {
                    if (item.keys.isEmpty()) {
                        pg.removeAt(i)
                        continue
                    }
                    if (item.keys.size == 1) {
                        pg[i] = Item(Item.APP, item.keys[0])
                    }
                }
                i++
            }
        }
    }

    fun pageOf(item: Item): Int {
        for (i in pages.indices) {
            if (pages[i].contains(item)) return i
        }
        return -1
    }

    fun toJson(): String {
        val o = JSONObject()
        val pa = JSONArray()
        for (pg in pages) {
            val arr = JSONArray()
            for (item in pg) {
                val j = JSONObject()
                j.put("t", item.type)
                j.put("id", item.id)
                j.put("n", item.name)
                j.put("s", item.size)
                val k = JSONArray()
                for (x in item.keys) k.put(x)
                j.put("k", k)
                arr.put(j)
            }
            pa.put(arr)
        }
        o.put("pages", pa)
        val d = JSONArray()
        for (x in dock) d.put(x)
        o.put("dock", d)
        val rm = JSONArray()
        for (x in removed) rm.put(x)
        o.put("removed", rm)
        return o.toString()
    }

    companion object {
        fun fromJson(s: String): Tata? {
            try {
                val o = JSONObject(s)
                val t = Tata()
                val pa = o.getJSONArray("pages")
                for (i in 0 until pa.length()) {
                    val arr = pa.getJSONArray(i)
                    val pg = ArrayList<Item>()
                    for (j in 0 until arr.length()) {
                        val jo = arr.getJSONObject(j)
                        val item = Item(jo.getInt("t"), jo.getString("id"))
                        item.name = jo.optString("n", "")
                        item.size = jo.optString("s", "1x1")
                        val k = jo.optJSONArray("k")
                        if (k != null) {
                            for (x in 0 until k.length()) item.keys.add(k.getString(x))
                        }
                        pg.add(item)
                    }
                    t.pages.add(pg)
                }
                val d = o.optJSONArray("dock")
                if (d != null) {
                    for (x in 0 until d.length()) t.dock.add(d.getString(x))
                }
                val rm = o.optJSONArray("removed")
                if (rm != null) {
                    for (x in 0 until rm.length()) t.removed.add(rm.getString(x))
                }
                return t
            } catch (e: Exception) {
                return null
            }
        }
    }
}
