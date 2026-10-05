/* ES5 only: also shared with the executable navigation checks. */
(function (root) {
    function next(index, key, count, columns, gridCount) {
        if (!count) return -1;
        var grid = gridCount > 0, inGrid = grid && index < gridCount;
        if (grid) {
            if (inGrid) {
                if (key === 'right' && (index + 1) % columns && index + 1 < gridCount) return index + 1;
                if (key === 'left' && index % columns) return index - 1;
                if (key === 'down') return Math.min(index + columns, gridCount);
                if (key === 'up') return Math.max(0, index - columns);
            } else {
                if (key === 'up') return gridCount - 1;
                if (key === 'left') return Math.max(gridCount, index - 1);
                if (key === 'right') return Math.min(count - 1, index + 1);
            }
            return index;
        }
        var delta = key === 'down' ? columns : key === 'up' ? -columns : key === 'right' ? 1 : -1;
        return (index + delta + count) % count;
    }
    root.STGNavigation = { next: next };
    if (typeof module !== 'undefined') module.exports = root.STGNavigation;
}(this));
