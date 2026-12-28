const assert = require('assert').strict;
const navigation = require('../app/src/main/assets/ui/navigation.js');
const next = navigation.next, photo = navigation.photo;
assert.equal(next(0, 'up', 4), 3, 'actions wrap backwards');
assert.equal(next(3, 'down', 4), 0, 'actions wrap forwards');
assert.equal(next(0, 'down', 3), 1, 'home uses a vertical action stack');
assert.equal(next(0, 'down', 0), -1);
assert.equal(photo(5, 'right', 40, 6), 6, 'the cursor runs on into the next row');
assert.equal(photo(18, 'left', 40, 6), 17, 'and back into the previous page');
assert.equal(photo(14, 'down', 40, 6), 20, 'down continues on the next page in the same column');
assert.equal(photo(20, 'up', 40, 6), 14);
assert.equal(photo(3, 'up', 40, 6), 3, 'the first row is the top');
assert.equal(photo(35, 'down', 40, 6), 39, 'a shorter last row is reachable from every column');
assert.equal(photo(37, 'down', 40, 6), 37, 'the last row is the bottom');
assert.equal(photo(0, 'left', 40, 6), 0, 'no jump from the newest to the oldest photo');
assert.equal(photo(39, 'right', 40, 6), 39);
assert.equal(photo(0, 'down', 0, 6), -1, 'an empty gallery has no cursor');
for (let count = 1; count <= 40; count++) {
    for (let index = 0; index < count; index++) {
        for (const key of ['up', 'down', 'left', 'right']) {
            const result = photo(index, key, count, 6);
            assert.ok(result >= 0 && result < count, 'cursor stays on a photo');
        }
    }
}
console.log('Navigation checks passed');
