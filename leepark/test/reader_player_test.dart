import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:image/image.dart' as img;

import 'package:Lee_park/images/park_image.dart';
import 'package:Lee_park/ui/reader/reader_filmstrip.dart';
import 'package:Lee_park/ui/reader/reader_gallery.dart';
import 'package:Lee_park/ui/theme.dart';

ParkImage _placeholderProvider(int index) =>
    ParkImage(source: 's', localPath: '/nonexistent/thumb-$index.png');

Widget _app(Widget child) => MaterialApp(
  theme: ParkTheme.of(Brightness.dark, const Color(ParkTheme.defaultAccent)),
  home: Scaffold(
    backgroundColor: Colors.black,
    body: Align(alignment: Alignment.topLeft, child: child),
  ),
);

void main() {
  testWidgets('filmstrip shows title, numbered placeholders and jumps on tap', (
    tester,
  ) async {
    var current = 2;
    late StateSetter setState;
    await tester.pumpWidget(
      _app(
        SizedBox(
          width: 360,
          child: StatefulBuilder(
            builder: (context, set) {
              setState = set;
              return ReaderFilmstrip(
                count: 6,
                focusPage: current,
                selectedPages: {current},
                rtl: false,
                providerOf: _placeholderProvider,
                enabled: false,
                onJump: (index) => setState(() => current = index),
              );
            },
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('图集缩略图'), findsOneWidget);
    expect(find.text('共 6 张'), findsOneWidget);
    expect(
      find.descendant(
        of: find.byKey(ReaderFilmstrip.tileKey(0)),
        matching: find.text('1'),
      ),
      findsOneWidget,
    );
    expect(
      find.byKey(const ValueKey('reader-filmstrip-current-2')),
      findsOneWidget,
    );

    await tester.tap(find.byKey(ReaderFilmstrip.tileKey(4)));
    await tester.pumpAndSettle();

    expect(current, 4);
    expect(
      find.byKey(const ValueKey('reader-filmstrip-current-4')),
      findsOneWidget,
    );
    expect(
      find.byKey(const ValueKey('reader-filmstrip-current-2')),
      findsNothing,
    );
  });

  testWidgets('filmstrip orders thumbnails right-to-left for RTL manga', (
    tester,
  ) async {
    await tester.pumpWidget(
      _app(
        SizedBox(
          width: 360,
          child: ReaderFilmstrip(
            count: 4,
            focusPage: 0,
            selectedPages: const {0},
            rtl: true,
            providerOf: _placeholderProvider,
            enabled: false,
            onJump: (_) {},
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final first = tester.getCenter(find.byKey(ReaderFilmstrip.tileKey(0))).dx;
    final second = tester.getCenter(find.byKey(ReaderFilmstrip.tileKey(1))).dx;
    final third = tester.getCenter(find.byKey(ReaderFilmstrip.tileKey(2))).dx;
    expect(first, greaterThan(second));
    expect(second, greaterThan(third));
  });

  testWidgets('filmstrip scrolls horizontally and follows the current page', (
    tester,
  ) async {
    var current = 0;
    late StateSetter setState;
    await tester.pumpWidget(
      _app(
        SizedBox(
          width: 220,
          child: StatefulBuilder(
            builder: (context, set) {
              setState = set;
              return ReaderFilmstrip(
                count: 20,
                focusPage: current,
                selectedPages: {current},
                rtl: false,
                providerOf: _placeholderProvider,
                enabled: false,
                onJump: (index) => setState(() => current = index),
              );
            },
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    setState(() => current = 15);
    await tester.pumpAndSettle();

    final rect = tester.getRect(find.byKey(ReaderFilmstrip.tileKey(15)));
    expect(rect.left, greaterThanOrEqualTo(0));
    expect(rect.right, lessThanOrEqualTo(220));

    final scrollable = find.descendant(
      of: find.byType(ReaderFilmstrip),
      matching: find.byType(Scrollable),
    );
    final before = tester.state<ScrollableState>(scrollable).position.pixels;
    await tester.drag(
      find.byKey(const ValueKey('reader-filmstrip-list')),
      const Offset(120, 0),
    );
    await tester.pumpAndSettle();
    final after = tester.state<ScrollableState>(scrollable).position.pixels;
    expect(after, isNot(before));
  });

  testWidgets(
    'breath gallery cards keep 10dp inset, 14dp radius and seam label',
    (tester) async {
      await tester.pumpWidget(
        _app(
          SizedBox(
            width: 390,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ReaderBreathGalleryPage(
                  index: 0,
                  total: 20,
                  gap: 12,
                  child: const SizedBox(height: 120),
                ),
                ReaderBreathGalleryPage(
                  index: 1,
                  total: 20,
                  gap: 12,
                  child: const SizedBox(height: 120),
                ),
              ],
            ),
          ),
        ),
      );

      final frame = tester.widget<Padding>(
        find.byKey(const ValueKey('reader-gallery-frame-0')),
      );
      expect(frame.padding, const EdgeInsets.symmetric(horizontal: 10));
      final card = tester.widget<Container>(
        find.byKey(const ValueKey('reader-gallery-card-0')),
      );
      final decoration = card.decoration! as BoxDecoration;
      expect(decoration.borderRadius, BorderRadius.circular(14));

      final card0 = tester.getRect(
        find.byKey(const ValueKey('reader-gallery-card-0')),
      );
      final card1 = tester.getRect(
        find.byKey(const ValueKey('reader-gallery-card-1')),
      );
      final seam = tester.getRect(
        find.byKey(const ValueKey('reader-gallery-seam-0')),
      );
      final label = tester.getRect(find.text('01 / 20'));
      expect(seam.height, closeTo(ReaderBreathGallery.seamHeight(12), 0.01));
      expect(seam.height, greaterThanOrEqualTo(12));
      expect(seam.top, closeTo(card0.bottom, 0.01));
      expect(seam.bottom, lessThanOrEqualTo(card1.top + 0.01));
      expect(label.top, greaterThanOrEqualTo(seam.top));
      expect(label.bottom, lessThanOrEqualTo(seam.bottom));
      expect(find.text('02 / 20'), findsOneWidget);
    },
  );

  testWidgets('breath gallery gap 0 collapses seam and moves label onto card', (
    tester,
  ) async {
    await tester.pumpWidget(
      _app(
        SizedBox(
          width: 390,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              ReaderBreathGalleryPage(
                index: 0,
                total: 20,
                gap: 0,
                child: const SizedBox(height: 120),
              ),
              ReaderBreathGalleryPage(
                index: 1,
                total: 20,
                gap: 0,
                child: const SizedBox(height: 120),
              ),
            ],
          ),
        ),
      ),
    );

    expect(find.byKey(const ValueKey('reader-gallery-seam-0')), findsNothing);
    final card0 = tester.getRect(
      find.byKey(const ValueKey('reader-gallery-card-0')),
    );
    final card1 = tester.getRect(
      find.byKey(const ValueKey('reader-gallery-card-1')),
    );
    expect(card1.top, closeTo(card0.bottom, 0.01));
    expect(card0.height, 120);

    final label = tester.getRect(find.text('01 / 20'));
    expect(label.left, greaterThanOrEqualTo(card0.left));
    expect(label.top, greaterThanOrEqualTo(card0.top));
    expect(label.top, lessThan(card0.top + 60));
    expect(label.right, lessThan(card0.right));
  });

  testWidgets('breath gallery hides in-flow page labels when disabled', (
    tester,
  ) async {
    await tester.pumpWidget(
      _app(
        SizedBox(
          width: 390,
          child: ReaderBreathGalleryPage(
            index: 0,
            total: 3,
            gap: 12,
            showPageNumber: false,
            child: const SizedBox(height: 120),
          ),
        ),
      ),
    );
    expect(find.text('01 / 03'), findsNothing);
  });

  testWidgets('decodeReaderThumbnail caps size while keeping aspect ratio', (
    tester,
  ) async {
    final source = img.Image(width: 600, height: 800);
    img.fill(source, color: img.ColorRgb8(20, 40, 60));
    final bytes = Uint8List.fromList(img.encodePng(source));
    final decoded = await tester.runAsync(() => decodeReaderThumbnail(bytes));
    expect(decoded, isNotNull);
    expect(decoded!.width, lessThanOrEqualTo(ReaderFilmstrip.maxDecodeWidth));
    expect(decoded.height, lessThanOrEqualTo(ReaderFilmstrip.maxDecodeHeight));
    expect(decoded.width / decoded.height, closeTo(600 / 800, 0.02));
    decoded.dispose();
  });
}
