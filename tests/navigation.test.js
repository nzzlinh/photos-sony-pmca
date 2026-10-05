const assert = require('assert').strict;
const navigation = require('../app/src/main/assets/ui/navigation.js');
const next = navigation.next;
assert.equal(next(3, 'right', 18, 4, 12), 3, 'gallery must not wrap across a row');
assert.equal(next(4, 'left', 18, 4, 12), 4);
assert.equal(next(8, 'down', 18, 4, 12), 12, 'last row enters footer');
assert.equal(next(12, 'up', 18, 4, 12), 11, 'footer returns to gallery');
assert.equal(next(4, 'down', 11, 4, 5), 5, 'partial row enters footer');
assert.equal(next(0, 'up', 4, 2, 0), 2, 'menu wraps vertically');
assert.equal(next(3, 'right', 4, 2, 0), 0, 'menu wraps horizontally');
assert.equal(next(0, 'up', 6, 1, 0), 5, 'empty gallery remains navigable');
assert.equal(next(0, 'down', 0, 4, 0), -1);
for (let grid = 0; grid <= 12; grid++) {
    for (let index = 0; index < grid + 6; index++) {
        for (const key of ['up', 'down', 'left', 'right']) {
            const result = next(index, key, grid + 6, 4, grid);
            assert.ok(result >= 0 && result < grid + 6, 'focus stays in range');
        }
    }
}
console.log('Navigation checks passed');
