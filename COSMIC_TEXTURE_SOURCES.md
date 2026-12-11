# Cosmic vision texture sources

Earth, Mars, and Moon cube-face textures are derived from NASA imagery. Their
512px atlas faces retain the source terrain while applying restrained color
grading and crisp five-bit material colors for the game's cubic style. The Sun
surface is generated as a seamless, detailed plasma texture. These adaptations
do not imply endorsement by NASA.

- Earth: Blue Marble: Next Generation, NASA Earth Observatory / Reto Stöckli,
  [July 2004 base map](https://science.nasa.gov/earth/earth-observatory/blue-marble-next-generation/base-map/).
- Mars: NASA/JPL-Caltech and USGS,
  [Mars image texture](https://science.nasa.gov/3d-resources/mars/).
- Moon: NASA Scientific Visualization Studio, Ernie Wright, Noah Petro and the
  LRO instrument teams, [CGI Moon Kit](https://svs.gsfc.nasa.gov/4720/).
- Earth's dark ocean is gently brightened; Mars is shifted toward a rust and
  ochre range; the Moon is treated as a neutral stone surface.
- Each face has a one-pixel replicated edge. The renderer uses nearest sampling
  so terrain detail stays sharp without the old 16x16 placeholder patterns.
- NASA's [media usage guidelines](https://www.nasa.gov/nasa-brand-center/images-and-media/)
  apply to the source imagery.

For regeneration, supply `earth.jpg`, `mars.jpg`, and `moon.jpg` in a directory
and run:

```
python tools/generate_cosmic_cubemaps.py --source-dir <directory>
```
