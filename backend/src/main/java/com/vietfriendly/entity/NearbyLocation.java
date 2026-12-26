package com.vietfriendly.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.time.Duration;

/** A 0.02 degree grid. The device sends only the cell, never a GPS fix. */
@Embeddable
public class NearbyLocation {
    public static final double RADIANS_PER_CELL = Math.toRadians(0.02);
    public static final double EARTH_KM = 6371.0;
    private static final long SHARING_MILLIS = Duration.ofHours(24).toMillis();

    @Column(name = "nearby_lat_cell")
    private Integer latitudeCell;
    @Column(name = "nearby_lon_cell")
    private Integer longitudeCell;
    @Column(name = "nearby_until")
    private Long expiresAt;

    protected NearbyLocation() {}

    public NearbyLocation(int latitudeCell, int longitudeCell, long now) {
        if (latitudeCell < -4500 || latitudeCell > 4500 || longitudeCell < -9000 || longitudeCell > 9000) {
            throw new IllegalArgumentException("Invalid grid cell");
        }
        this.latitudeCell = latitudeCell;
        this.longitudeCell = longitudeCell;
        this.expiresAt = now + SHARING_MILLIS;
    }

    public boolean activeAt(long now) {
        return latitudeCell != null && longitudeCell != null && expiresAt != null && expiresAt > now;
    }

    public Long expiresAt() { return expiresAt; }
    public Integer latitudeCell() { return latitudeCell; }
    public Integer longitudeCell() { return longitudeCell; }
    public double latitudeRadians() { return latitudeCell * RADIANS_PER_CELL; }
    public double longitudeRadians() { return longitudeCell * RADIANS_PER_CELL; }

    public int approximateKmTo(NearbyLocation other) {
        double lat = latitudeRadians();
        double otherLat = other.latitudeRadians();
        double cosine = Math.sin(lat) * Math.sin(otherLat) + Math.cos(lat) * Math.cos(otherLat)
                * Math.cos(longitudeRadians() - other.longitudeRadians());
        double km = EARTH_KM * Math.acos(Math.max(-1, Math.min(1, cosine)));
        // Do not distinguish people within the closest 3 km.
        return Math.max(3, (int) Math.ceil(km));
    }
}
