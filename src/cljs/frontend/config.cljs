(ns frontend.config)

(def debug?
  ^boolean goog.DEBUG)

(goog-define api-base "https://gowherene.onrender.com")

(def parse-path
  (str api-base "/parse/"))

(def health-path
  (str api-base "/health"))
