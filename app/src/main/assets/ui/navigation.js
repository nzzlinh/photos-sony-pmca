/* ES5 only: also shared with the executable navigation checks. */
(function (root) {
    /* Lists of actions wrap around. */
    function next(index, key, count) {
        if (!count) return -1;
        return (index + (key === 'down' || key === 'right' ? 1 : -1) + count) % count;
    }
    /* Photos are one long row cut into columns: moving runs on across rows and pages, and stops at both ends. */
    function photo(index, key, count, columns) {
        if (!count) return -1;
        if (key === 'left') return Math.max(0, index - 1);
        if (key === 'right') return Math.min(count - 1, index + 1);
        if (key === 'up') return index < columns ? index : index - columns;
        // A shorter last row is still reachable from every column.
        return Math.floor(index / columns) === Math.floor((count - 1) / columns) ? index : Math.min(count - 1, index + columns);
    }
    root.STGNavigation = { next: next, photo: photo };
    if (typeof module !== 'undefined') module.exports = root.STGNavigation;
}(this));
