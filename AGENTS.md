# AGENTS.md

## Overview

* Clojure backend (`src/clj/`, `test/`): HTTP API, HTML address extraction, and
  OneMap geocoding.
* ClojureScript frontend (`src/cljs/`, `resources/public/`): Reagent, re-frame,
  and MapLibre GL JS built with `shadow-cljs`.

## Backend Workflow

* Iterate REPL-first: reuse an existing REPL (check `.nrepl-port`) or keep a
  single dev REPL running rather than spawning a new JVM per check.
* Reload namespaces and new dependencies in the live REPL, and run focused
  tests there before running broader suites.
* Run `clj-kondo --lint src test` for fast static checks before evaluating.

## Frontend Workflow

* Use `shadow-cljs` watch mode for development and hot reloading; reserve
  `make frontend` for verifying production `:advanced` builds.
* Keep `^js` type hints on JS interop objects so `:advanced` compilation
  preserves method names.
* MapLibre uses GeoJSON `[lng, lat]` coordinate order. Preserve attributions
  for map tiles, transit data, and OneMap geocoding.

## Deployment

* Pushing to `master` deploys both the backend (Render) and frontend (GitHub
  Actions to Netlify).
