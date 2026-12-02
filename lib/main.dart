// Rear Charge is derived from MRSS by AntiOblivionis (GPL-3.0).
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'charge_dashboard_page.dart';
import 'l10n/app_localizations.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  SystemChrome.setSystemUIOverlayStyle(
    const SystemUiOverlayStyle(
      statusBarColor: Colors.transparent,
      statusBarIconBrightness: Brightness.light,
      systemNavigationBarColor: Color(0xFF0B0D14),
      systemNavigationBarIconBrightness: Brightness.light,
    ),
  );
  runApp(const RearChargeApp());
}

class RearChargeApp extends StatelessWidget {
  const RearChargeApp({super.key, this.locale});
  final Locale? locale;
  @override
  Widget build(BuildContext context) => MaterialApp(
    debugShowCheckedModeBanner: false,
    title: 'Rear Charge',
    locale: locale,
    supportedLocales: const [
      Locale('zh', 'CN'),
      Locale('zh', 'TW'),
      Locale('en'),
    ],
    localizationsDelegates: const [
      AppLocalizations.delegate,
      GlobalMaterialLocalizations.delegate,
      GlobalWidgetsLocalizations.delegate,
      GlobalCupertinoLocalizations.delegate,
    ],
    theme: ThemeData(
      brightness: Brightness.dark,
      fontFamily: 'sans-serif',
      scaffoldBackgroundColor: const Color(0xFF0B0D14),
      colorScheme: ColorScheme.fromSeed(
        seedColor: const Color(0xFFBD93F9),
        brightness: Brightness.dark,
      ),
      useMaterial3: true,
      appBarTheme: const AppBarTheme(
        backgroundColor: Color(0xFF0B0D14),
        surfaceTintColor: Colors.transparent,
      ),
      inputDecorationTheme: const InputDecorationTheme(
        filled: true,
        fillColor: Color(0xFF191C29),
      ),
    ),
    home: const ChargeDashboardPage(),
  );
}
