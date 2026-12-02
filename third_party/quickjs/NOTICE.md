QuickJS JavaScript engine, MIT license.

This tree is QuickJS-ng 0.8.0 (the maintained QuickJS line). Copyrights
remain with Fabrice Bellard, Charlie Gordon, Ben Noordhuis and Saúl
Ibarra Corretgé. See LICENSE in this directory.

HolyVideo compiles it into libhv_qjs.so. The standard-library module
(quickjs-libc) is not linked, so a plugin cannot read files or open
sockets by itself. This is not HolyHub's embedding layer.
