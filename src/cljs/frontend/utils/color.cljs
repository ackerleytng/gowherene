(ns frontend.utils.color)

(def palette
  "Colorblind-safe, high-contrast colors tuned for a light basemap
  (Okabe-Ito / Paul Tol inspired, excluding pale yellow and grey)."
  ["#0072B2"  ;; blue
   "#D55E00"  ;; vermilion
   "#009E73"  ;; teal
   "#CC79A7"  ;; magenta
   "#332288"  ;; indigo
   "#B87300"  ;; deep amber
   "#882255"  ;; wine
   "#117733"]) ;; forest

(def ^:private golden-angle 137.508)

(defn- golden-angle-hsl
  "Fallback high-contrast color for indices beyond the curated palette."
  [idx]
  (let [hue (mod (* idx golden-angle) 360)]
    (str "hsl(" (.toFixed hue 1) ", 75%, 42%)")))

(defn next-color
  "Returns the first unused color from the curated palette, falling back to
  golden-angle HSL if all palette colors are currently in use."
  [used-colors]
  (let [used (set used-colors)]
    (or (first (remove used palette))
        (first (remove used (map golden-angle-hsl (drop (count palette) (range))))))))
