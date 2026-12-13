package it.tvhere.app.epg;

/** A channel as the guide lists it: its id in the guide, its name and the address of its logo, if any. */
public record Channel(String id, String name, String logo) {}
