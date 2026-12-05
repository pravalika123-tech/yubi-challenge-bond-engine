SHELL := /usr/bin/env bash

BENCHMARK_ITERATIONS ?= 50

.PHONY: build test package run bench clean docker-build docker-run

build:
	mvn -q -DskipTests clean package

test:
	mvn test

package:
	mvn -q clean package

run:
	docker build -t yubi-bond-engine .
	docker run --rm yubi-bond-engine

bench: build
	java -jar target/bond-pricing-engine-1.0.0.jar --input tests/test-data/sample_bonds.json --benchmark $(BENCHMARK_ITERATIONS)

clean:
	mvn -q clean

docker-build:
	docker build -t yubi-bond-engine .

docker-run:
	docker run --rm yubi-bond-engine
