(ns shadow-hooks
  (:require [clojure.java.io :as io]
            [clojure.java.shell :as sh]))

(defonce ^:private last-content (atom nil))

(defn bundle-external!
  {:shadow.build/stage :flush}
  [build-state]
  (let [mode (:shadow.build/mode build-state)
        src-path (get-in build-state [:shadow.build/config :js-options :external-index]
                         "target/external.js")
        out-path "target/dist/js/libs.js"
        src-file (io/file src-path)]
    (when (.exists src-file)
      (let [content (slurp src-file)
            cache-key [mode content]]
        (when (or (not= @last-content cache-key)
                  (not (.exists (io/file out-path))))
          (let [cmd (cond-> ["npx" "esbuild" src-path
                             "--bundle"
                             "--format=iife"
                             (str "--outfile=" out-path)]
                      (= :release mode) (conj "--minify"))
                {:keys [exit out err]} (apply sh/sh cmd)]
            (when (seq out) (print out))
            (when (seq err) (binding [*out* *err*] (print err)))
            (when-not (zero? exit)
              (throw (ex-info "esbuild failed" {:cmd cmd :exit exit})))
            (reset! last-content cache-key))))))
  build-state)
