import 'package:flutter_test/flutter_test.dart';
import 'package:Lee_park/ui/home/discover_shelf_gate.dart';

void main() {
  tearDown(DiscoverShelfGate.debugReset);

  test('limits concurrent active shelves', () {
    final got = <String>[];
    expect(DiscoverShelfGate.tryAcquire('a'), isTrue);
    expect(DiscoverShelfGate.tryAcquire('b'), isTrue);
    expect(DiscoverShelfGate.tryAcquire('c'), isTrue);
    expect(DiscoverShelfGate.tryAcquire('d'), isFalse);
    expect(DiscoverShelfGate.debugActiveCount, 3);

    DiscoverShelfGate.request('d', () => got.add('d'), priority: 3);
    DiscoverShelfGate.request('e', () => got.add('e'), priority: 1);
    expect(DiscoverShelfGate.debugQueuedCount, 2);

    DiscoverShelfGate.release('a');
    // priority 1 (e) before 3 (d)
    expect(got, ['e']);
    expect(DiscoverShelfGate.debugActiveCount, 3);

    DiscoverShelfGate.release('b');
    expect(got, ['e', 'd']);
    expect(DiscoverShelfGate.debugQueuedCount, 0);
  });

  test('cancel drops queue and releases', () {
    expect(DiscoverShelfGate.tryAcquire('a'), isTrue);
    expect(DiscoverShelfGate.tryAcquire('b'), isTrue);
    expect(DiscoverShelfGate.tryAcquire('c'), isTrue);
    var hit = false;
    DiscoverShelfGate.request('d', () => hit = true, priority: 0);
    DiscoverShelfGate.cancel('d');
    DiscoverShelfGate.release('a');
    expect(hit, isFalse);
    expect(DiscoverShelfGate.debugActiveCount, 2);
    DiscoverShelfGate.cancel('b');
    expect(DiscoverShelfGate.debugActiveCount, 1);
  });
}
