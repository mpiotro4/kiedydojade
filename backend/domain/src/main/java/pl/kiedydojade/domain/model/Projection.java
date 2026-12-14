package pl.kiedydojade.domain.model;

/** A point projected onto a route: distance from the route and distance along it, in metres. */
public record Projection(double distM, double alongM) {}
