// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                       VIEW ACTIONS
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Sort and filter. They only change the ViewState and then ask the view model to apply it.
// Rules (same as desktop): sorting CANCELS shuffle; filtering does not.

package com.example.musicplayer4.ui.actions

import com.example.musicplayer4.core.SortField
import com.example.musicplayer4.core.TagKind
import com.example.musicplayer4.ui.MainViewModel

class ViewActions(private val vm: MainViewModel) {

    private val lib get() = vm.library
    private val view get() = vm.view

    /** Re-run source -> filter -> sort and redraw. */
    private fun apply() {
        view.apply(lib, vm.session, true)
        vm.afterViewChange()
    }

    // ───────────────────────────────────── sort ─────────────────────────────────────

    fun setSort(field: SortField) {
        view.sortBy = field
        if (vm.session.shuffle) vm.session.cancelShuffle()   // sorting turns shuffle off
        apply()
    }

    fun toggleReverse() {
        if (view.sortBy == null) return
        view.sortReverse = !view.sortReverse
        apply()
    }

    /** Songs without the sorted field (no artist / album / genre) go first instead of last. */
    fun toggleMissingFirst() {
        if (view.sortBy == null) return
        view.sortMissingFirst = !view.sortMissingFirst
        apply()
    }

    fun clearSort() {
        view.sortBy = null; view.sortReverse = false; view.sortMissingFirst = false
        view.reload(lib, vm.session)
        vm.afterViewChange()
    }

    // ───────────────────────────────────── filter ─────────────────────────────────────

    private fun update(change: (com.example.musicplayer4.core.Filters) -> com.example.musicplayer4.core.Filters) {
        view.filters = change(view.filters)
        apply()
    }

    /** Pick any number of artists / albums / genres to keep. */
    fun pickFilterValues(kind: TagKind) {
        val options = lib.allTagValues(kind)
        if (options.isEmpty()) { vm.toast("No ${kind.name.lowercase()}s in the library yet."); return }
        val current = when (kind) { TagKind.ARTIST -> view.filters.artists; TagKind.ALBUM -> view.filters.albums; TagKind.GENRE -> view.filters.genres }
        vm.chooseMany("Filter by ${kind.name.lowercase()}", options, current.toSet()) { picked ->
            update { f -> when (kind) { TagKind.ARTIST -> f.copy(artists = picked); TagKind.ALBUM -> f.copy(albums = picked); TagKind.GENRE -> f.copy(genres = picked) } }
        }
    }

    /** "No artist" / "No album" / "No genre": show songs that have none (combines with picked values of that kind). */
    fun toggleMissing(kind: TagKind) = update { f ->
        f.copy(missing = if (kind in f.missing) f.missing - kind else f.missing + kind)
    }

    /** Choose which artists / albums are pinned to the top of the drawer and the browse lists. */
    fun pinTags(kind: TagKind) {
        val options = lib.allTagValues(kind)
        if (options.isEmpty()) { vm.toast("Nothing to pin yet."); return }
        val now = vm.pinned(kind).filter { it in options }.toSet()
        vm.chooseMany("Pin ${kind.name.lowercase()}s to the top", options, now) { picked -> vm.setPinned(kind, picked) }
    }

    fun toggleFavoritesOnly() = update { it.copy(favoritesOnly = !it.favoritesOnly) }

    fun pickDuration() {
        val f = view.filters
        vm.dialog = com.example.musicplayer4.ui.DialogSpec.DurationRange(f.minSeconds?.div(60), f.maxSeconds?.div(60)) { lo, hi ->
            update { it.copy(minSeconds = lo?.times(60), maxSeconds = hi?.times(60)) }
        }
    }

    fun clearFilters() = update { com.example.musicplayer4.core.Filters() }

    fun toggleHideSkipped() {
        view.hideSkipped = !view.hideSkipped
        vm.afterViewChange()
    }
}
