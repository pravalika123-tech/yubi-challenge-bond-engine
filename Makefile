SHELL := /usr/bin/env bash

.PHONY: build test package run clean docker-build docker-run

build:
	mvn -q -DskipTests clean package

test:
	mvn test

package:
	mvn -q clean package

run:
	java -jar target/bond-pricing-engine-1.0.0.jar --input tests/test-data/sample_bonds.json --benchmark 50

clean:
	mvn -q clean

docker-build:
	docker build -t yubi-bond-pricing-engine .

docker-run:
	docker run --rm yubi-bond-pricing-engine
