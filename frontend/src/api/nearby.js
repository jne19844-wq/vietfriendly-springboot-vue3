export const distanceOptions = [5, 10, 25, 50, 100];

export function locationCell({ latitude, longitude }) {
  if (!Number.isFinite(latitude) || Math.abs(latitude) > 90 ||
      !Number.isFinite(longitude) || Math.abs(longitude) > 180) {
    throw new RangeError('Invalid location');
  }
  // Only coarse grid indices leave the device. One cell spans 0.02°.
  return { latitudeCell: Math.round(latitude * 50), longitudeCell: Math.round(longitude * 50) };
}

export function requestLocationCell() {
  return new Promise((resolve, reject) => {
    if (!window.isSecureContext || !navigator.geolocation) {
      reject(new Error('unsupported'));
      return;
    }
    navigator.geolocation.getCurrentPosition(position => {
      try {
        resolve(locationCell(position.coords));
      } catch (err) {
        reject(err);
      }
    }, reject, { enableHighAccuracy: false, timeout: 12000, maximumAge: 60000 });
  });
}

export function distanceLabel(km) {
  if (!Number.isFinite(km) || km <= 0) return '';
  return km <= 3 ? '≤ 3 km' : '≈ ' + km + ' km';
}
