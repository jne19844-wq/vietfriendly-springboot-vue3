import test from 'node:test';
import assert from 'node:assert/strict';
import { distanceLabel, locationCell } from '../src/api/nearby.js';

test('the device only submits the nearest 0.02 degree grid cell', () => {
  assert.deepEqual(locationCell({ latitude: 10.804123, longitude: 106.695678, accuracy: 12 }),
    { latitudeCell: 540, longitudeCell: 5335 });
  assert.deepEqual(locationCell({ latitude: -90, longitude: 180 }),
    { latitudeCell: -4500, longitudeCell: 9000 });
  for (const coords of [{}, { latitude: 0, longitude: 181 }, { latitude: NaN, longitude: 0 }]) {
    assert.throws(() => locationCell(coords), RangeError);
  }
});

test('distance labels hide missing positions and group short distances', () => {
  assert.equal(distanceLabel(null), '');
  assert.equal(distanceLabel(undefined), '');
  assert.equal(distanceLabel(1), '≤ 3 km');
  assert.equal(distanceLabel(3), '≤ 3 km');
  assert.equal(distanceLabel(12), '≈ 12 km');
});
