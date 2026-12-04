package app.ringan.launcher

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

// Grid vertikal memakai setengah baris (SUB) supaya widget bisa setinggi 1,5 baris
const val SUB = 2

// Ukuran folder: sel yang dipakai (sc x sr, dalam baris penuh) dan isi ikon (gc x gr)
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

// Isi halaman: app, folder, atau widget. col/row = posisi bebas (row dalam setengah baris)
class Item(val type: Int, val id: String) {
    var name = ""
    var keys = ArrayList<String>()
    var fp = ArrayList<Int>()   // posisi isi folder (baris*4+kolom), sejajar dengan keys
    var size = "1x1"
    var col = -1
    var row = -1
    var kind = ""               // jenis widget
    var sc = 1                  // lebar widget (sel), -1 = selebar layar
    var sr = 1                  // tinggi widget dalam setengah baris
    var wid = -1                // id widget bawaan HP

    fun spanC(cols: Int): Int = when (type) {
        WIDGET -> if (sc < 0) cols else min(max(sc, 1), cols)
        FOLDER -> min(FolderSizes.get(size).sc, cols)
        else -> 1
    }

    // gr = jumlah setengah-baris di halaman
    fun spanR(gr: Int): Int = when (type) {
        WIDGET -> min(max(sr, 1), gr)
        FOLDER -> min(FolderSizes.get(size).sr * SUB, gr)
        else -> SUB
    }

    fun addApp(key: String) {
        var p = 0
        while (fp.contains(p)) p++
        keys.add(key)
        fp.add(p)
    }

    fun delApp(key: String) {
        val i = keys.indexOf(key)
        if (i >= 0) {
            keys.removeAt(i)
            fp.removeAt(i)
        }
    }

    fun retain(valid: Set<String>) {
        var i = 0
        while (i < keys.size) {
            if (keys[i] in valid) {
                i++
            } else {
                keys.removeAt(i)
                fp.removeAt(i)
            }
        }
    }

    // Pastikan tiap app di folder punya posisi unik
    fun fixFp() {
        while (fp.size < keys.size) fp.add(-1)
        while (fp.size > keys.size) fp.removeAt(fp.size - 1)
        val used = HashSet<Int>()
        for (i in keys.indices) {
            var p = fp[i]
            if (p < 0 || used.contains(p)) {
                p = 0
                while (used.contains(p)) p++
                fp[i] = p
            }
            used.add(p)
        }
    }

    companion object {
        const val APP = 0
        const val FOLDER = 1
        const val WIDGET = 2
    }
}

class Slot(val item: Item, val col: Int, val row: Int, val spanC: Int, val spanR: Int)

// Tata letak layar utama: halaman, dock, dan app yang disembunyikan dari layar utama
class Tata {
    var pages: MutableList<MutableList<Item>> = ArrayList()
    var dock: MutableList<String> = ArrayList()
    var removed: MutableSet<String> = HashSet()

    // Apakah kotak (c,r,sc,sr) kosong? gr = jumlah setengah-baris; ign = item yang diabaikan
    fun free(items: List<Item>, cols: Int, gr: Int, c: Int, r: Int, sc: Int, sr: Int, ign: Item?): Boolean {
        if (c < 0 || r < 0 || c + sc > cols || r + sr > gr) return false
        for (o in items) {
            if (o === ign || o.col < 0) continue
            if (c < o.col + o.spanC(cols) && o.col < c + sc && r < o.row + o.spanR(gr) && o.row < r + sr) return false
        }
        return true
    }

    // Tempat kosong terdekat dari (c,r)
    fun nearest(items: List<Item>, cols: Int, gr: Int, c: Int, r: Int, sc: Int, sr: Int, ign: Item?): IntArray? {
        var best: IntArray? = null
        var bd = Int.MAX_VALUE
        for (rr in 0..gr - sr) {
            for (cc in 0..cols - sc) {
                if (free(items, cols, gr, cc, rr, sc, sr, ign)) {
                    val d = (cc - c) * (cc - c) + (rr - r) * (rr - r)
                    if (d < bd) {
                        bd = d
                        best = intArrayOf(cc, rr)
                    }
                }
            }
        }
        return best
    }

    // Rapikan satu halaman: posisi tersimpan dipertahankan, yang bentrok/belum punya posisi diisi ke tempat kosong pertama
    fun fit(items: MutableList<Item>, cols: Int, gr: Int): List<Item> {
        val ok = ArrayList<Item>()
        val pending = ArrayList<Item>()
        for (x in items) {
            if (x.col >= 0 && free(ok, cols, gr, x.col, x.row, x.spanC(cols), x.spanR(gr), null)) ok.add(x) else pending.add(x)
        }
        val over = ArrayList<Item>()
        for (x in pending) {
            val sc = x.spanC(cols)
            val sr = x.spanR(gr)
            var placed = false
            var r = 0
            while (!placed && r + sr <= gr) {
                var c = 0
                while (!placed && c + sc <= cols) {
                    if (free(ok, cols, gr, c, r, sc, sr, null)) {
                        x.col = c
                        x.row = r
                        ok.add(x)
                        placed = true
                    }
                    c++
                }
                r++
            }
            if (!placed) over.add(x)
        }
        items.clear()
        items.addAll(ok)
        return over
    }

    // Yang tidak muat di satu halaman dipindah ke halaman berikutnya
    fun normalize(cols: Int, gr: Int) {
        var p = 0
        while (p < pages.size) {
            val over = fit(pages[p], cols, gr)
            if (over.isNotEmpty()) {
                if (p + 1 >= pages.size) pages.add(ArrayList())
                for (o in over) o.col = -1
                pages[p + 1].addAll(0, over)
            }
            p++
        }
    }

    fun slotsOf(items: List<Item>, cols: Int, gr: Int): List<Slot> =
        items.filter { it.col >= 0 }.map { Slot(it, it.col, it.row, it.spanC(cols), it.spanR(gr)) }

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
                    item.delApp(key)
                }
            }
        }
        cleanFolders()
    }

    // Folder kosong dihapus, folder berisi 1 app jadi app biasa (posisi tetap)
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
                        val a = Item(Item.APP, item.keys[0])
                        a.col = item.col
                        a.row = item.row
                        pg[i] = a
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
        o.put("v", 2)
        val pa = JSONArray()
        for (pg in pages) {
            val arr = JSONArray()
            for (item in pg) {
                val j = JSONObject()
                j.put("t", item.type)
                j.put("id", item.id)
                j.put("n", item.name)
                j.put("s", item.size)
                j.put("c", item.col)
                j.put("r", item.row)
                j.put("kd", item.kind)
                j.put("sc", item.sc)
                j.put("sr", item.sr)
                j.put("w", item.wid)
                val k = JSONArray()
                for (x in item.keys) k.put(x)
                j.put("k", k)
                val f = JSONArray()
                for (x in item.fp) f.put(x)
                j.put("f", f)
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
        // Data lama (baris penuh) diubah ke setengah baris. Halaman bernuansa widget disusun ulang rapat
        private fun migrasi(pg: MutableList<Item>) {
            val adaW = pg.any { it.type == Item.WIDGET }
            for (x in pg) {
                if (x.type == Item.WIDGET) {
                    x.sr = if (x.kind == "clockbig" || x.kind == "aw") x.sr * SUB else 3
                }
                if (adaW) {
                    x.col = -1
                    x.row = -1
                } else if (x.row >= 0) {
                    x.row = x.row * SUB
                }
            }
            if (adaW) {
                pg.sortWith(compareBy<Item>(
                    { if (it.type == Item.WIDGET) 0 else if (it.type == Item.FOLDER) 1 else 2 },
                    { -((if (it.sc < 0) 8 else it.sc) * it.sr) }
                ))
            }
        }

        fun fromJson(s: String): Tata? {
            try {
                val o = JSONObject(s)
                val ver = o.optInt("v", 1)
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
                        item.col = jo.optInt("c", -1)
                        item.row = jo.optInt("r", -1)
                        item.kind = jo.optString("kd", "")
                        item.sc = jo.optInt("sc", 1)
                        item.sr = jo.optInt("sr", 1)
                        item.wid = jo.optInt("w", -1)
                        val k = jo.optJSONArray("k")
                        if (k != null) {
                            for (x in 0 until k.length()) item.keys.add(k.getString(x))
                        }
                        val f = jo.optJSONArray("f")
                        if (f != null) {
                            for (x in 0 until f.length()) item.fp.add(f.getInt(x))
                        }
                        item.fixFp()
                        if (item.type == Item.WIDGET && item.kind.isEmpty()) {
                            item.kind = "photo1"
                            item.sc = -1
                            item.sr = 2
                        }
                        pg.add(item)
                    }
                    if (ver < 2) migrasi(pg)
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
