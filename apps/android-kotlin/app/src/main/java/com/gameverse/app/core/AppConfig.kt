package com.gameverse.app.core

/**
 * Single-backend GameVerse API (same base URL the Capacitor app and the
 * website use). Economy routes are served by this same Worker.
 * Source of truth for routes: backend/api-worker/src/index.ts and
 * backend/economy-service/src/index.ts (mounted by the api worker).
 */
object AppConfig {
    const val API_BASE_URL = "https://gameverse-api.vid0.workers.dev"
    const val APP_VERSION = "0.4.0"
    const val DEEP_LINK_SCHEME = "gameverse"

    /** Public website (account/discovery/Studio live there, not in-app). */
    const val WEBSITE_BASE_URL = "https://gameverse-website.pages.dev"

    /** Developer Studio on the website; opened via browser intent. */
    const val STUDIO_URL = "$WEBSITE_BASE_URL/studio"

    /**
     * Package authenticity trust anchor: the production Ed25519 public
     * key (raw 32 bytes, 64 hex chars) is pinned below. With
     * [REQUIRE_PACKAGE_SIGNATURE] true, downloads fail closed rather
     * than trusting a server-advertised key. Never put a private key here.
     */
    val PINNED_PACKAGE_PUBLIC_KEYS_HEX: Set<String> = setOf("d26e5f0a74b6807405be16b385252c5d78fedf5fbb6bc9d562fc2c8a8934365e")
    const val REQUIRE_PACKAGE_SIGNATURE = true
}
