import 'package:flutter/material.dart';

import 'components.dart';

/// Scaffold whose body draws under a progressive [PageHeader].
///
/// Callers should pad the scroll body's top with
/// [PageHeader.bodyTopInset] (or include that in an existing padding) so the
/// first row clears the title, while later rows can show through the frosted
/// header as they scroll up.
class ParkPageScaffold extends StatelessWidget {
  const ParkPageScaffold({
    super.key,
    required this.appBar,
    required this.body,
    this.floatingActionButton,
    this.bottomNavigationBar,
    this.backgroundColor,
    this.resizeToAvoidBottomInset,
  });

  final PreferredSizeWidget appBar;
  final Widget body;
  final Widget? floatingActionButton;
  final Widget? bottomNavigationBar;
  final Color? backgroundColor;
  final bool? resizeToAvoidBottomInset;

  @override
  Widget build(BuildContext context) => Scaffold(
        extendBodyBehindAppBar: true,
        appBar: appBar,
        backgroundColor: backgroundColor,
        resizeToAvoidBottomInset: resizeToAvoidBottomInset,
        floatingActionButton: floatingActionButton,
        bottomNavigationBar: bottomNavigationBar,
        body: body,
      );
}
