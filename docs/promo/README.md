# Promo film, Hebrew and English (26 s, 1080x1920)
Drawn in code, with real app screens showing made-up events. Needs Playwright with Chromium, Python with numpy and scipy, and ffmpeg.

    node shoot.js test 6.2,12   # single moments as t0.jpg, t1.jpg
    node shoot.js full && python3 sound.py     # English: node shoot.js full en
    ffmpeg -framerate 30 -i frames/%04d.jpg -i sound.wav -c:v libx264 -crf 18 -vf "scale=in_range=pc:out_range=tv,format=yuv420p" -c:a aac -shortest film.mp4

All words are in `film.html`: the Hebrew ones where they are drawn, the English ones in the table at the top.

A second film (28 s) shows the address search: add `address` to both commands (`node shoot.js full en address && python3 sound.py address`). Its words, timing and screens (`trip_*.png`) are in `address.js`.
