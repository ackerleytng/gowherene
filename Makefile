all: backend frontend

frontend: target/dist/js/main.js target/dist/css/style.css target/dist/img/gowherene.svg target/dist/img/spinner.svg target/dist/data/sg-mrt.geojson target/dist/maplibre-gl.css target/dist/maplibre-gl-worker.mjs target/dist/index.html

target/dist/js/main.js:
	npx shadow-cljs release app

target/dist/maplibre-gl%: node_modules/maplibre-gl/dist/maplibre-gl%
	mkdir -p $$(dirname $@)
	cp $< $@

target/dist/%: resources/public/%
	mkdir -p $$(dirname $@)
	cp $< $@

backend: target/gowherene.jar

target/gowherene.jar:
	clojure -T:build uber

clean:
	rm -rf target

.PHONY: all frontend backend clean
