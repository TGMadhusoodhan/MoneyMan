import 'dart:async';
import 'package:flutter/material.dart';
import 'package:hive_flutter/hive_flutter.dart';
import 'package:intl/intl.dart';

import 'models/transaction.dart';
import 'models/todo.dart';
import 'widgets/new_transaction.dart';
import 'widgets/chart_screen.dart';
import 'widgets/todo_screen.dart';

// -----------------------------------------------------------------------------
//  🚀 Entry‑point
// -----------------------------------------------------------------------------
Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();

  // Hive — local database
  await Hive.initFlutter();
  Hive.registerAdapter(TransactionAdapter());
  Hive.registerAdapter(TodoAdapter());
  await Hive.openBox<Transaction>('transactions');
  await Hive.openBox<Todo>('todos');
  await Hive.openBox<double>('settings');

  runApp(const MoneyMan());
}

// -----------------------------------------------------------------------------
//  🌱 Root widget
// -----------------------------------------------------------------------------
class MoneyMan extends StatelessWidget {
  const MoneyMan({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'Money Man',
      theme: ThemeData(primarySwatch: Colors.green),
      home: const SplashScreen(), // ⬅ initial screen
    );
  }
}

// -----------------------------------------------------------------------------
//  🎬 Splash screen — shows logo for 2 s then goes to HomeScreen
// -----------------------------------------------------------------------------
class SplashScreen extends StatefulWidget {
  const SplashScreen({Key? key}) : super(key: key);

  @override
  State<SplashScreen> createState() => _SplashScreenState();
}

class _SplashScreenState extends State<SplashScreen> {
  @override
  void initState() {
    super.initState();
    // Wait two seconds then replace with HomeScreen
    Timer(const Duration(seconds: 2), () {
      Navigator.of(context).pushReplacement(
        MaterialPageRoute(builder: (_) => const HomeScreen()),
      );
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color.fromARGB(255, 0, 0, 0),
      body: Center(
        child: Image.asset(
          'assets/logo.png',
          width: 800,
        ),
      ),
    );
  }
}

// -----------------------------------------------------------------------------
//  📅  Period filter enum
// -----------------------------------------------------------------------------
enum TimePeriod { today, week, month }

// -----------------------------------------------------------------------------
//  🏠  Home screen (unchanged)
// -----------------------------------------------------------------------------
class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  late final Box<Transaction> _txBox;
  late final Box<Todo> _todoBox;
  late final Box<double> _settingsBox;

  TimePeriod _selectedPeriod = TimePeriod.today;

  @override
  void initState() {
    super.initState();
    _txBox = Hive.box<Transaction>('transactions');
    _todoBox = Hive.box<Todo>('todos');
    _settingsBox = Hive.box<double>('settings');
  }

  // ───────────────────────────────────────── Budget helpers ──────
  void _showBudgetDialog() {
    final current = _settingsBox.get('monthlyBudget', defaultValue: 0.0)!;
    final ctrl = TextEditingController(text: current.toStringAsFixed(0));

    showDialog(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Set monthly budget'),
        content: TextField(
          controller: ctrl,
          keyboardType: TextInputType.number,
          decoration: const InputDecoration(prefixText: '₹'),
        ),
        actions: [
          TextButton(onPressed: () => Navigator.of(ctx).pop(), child: const Text('Cancel')),
          ElevatedButton(
            onPressed: () {
              final value = double.tryParse(ctrl.text) ?? 0.0;
              _settingsBox.put('monthlyBudget', value);
              Navigator.of(ctx).pop();
              setState(() {});
            },
            child: const Text('Save'),
          )
        ],
      ),
    );
  }

  // ───────────────────────────────────────── CRUD helpers ─────────
  void _showAddTxSheet() {
    showModalBottomSheet(
      context: context,
      builder: (_) => NewTransaction(addTx: _addTransaction),
    );
  }

  void _addTransaction(String title, double amount, DateTime date, String tag) {
    _txBox.add(Transaction(
      id: DateTime.now().toIso8601String(),
      title: title,
      amount: amount,
      date: date,
      tag: tag,
    ));
  }

  void _deleteTransaction(String id) {
    showDialog(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Delete transaction'),
        content: const Text('Are you sure?'),
        actions: [
          TextButton(onPressed: () => Navigator.of(ctx).pop(), child: const Text('Cancel')),
          ElevatedButton(
            style: ElevatedButton.styleFrom(backgroundColor: Colors.red),
            onPressed: () {
              final index = _txBox.values.toList().indexWhere((e) => e.id == id);
              if (index != -1) _txBox.deleteAt(index);
              Navigator.of(ctx).pop();
            },
            child: const Text('Delete'),
          )
        ],
      ),
    );
  }

  // ───────────────────────────────────────── Build ────────────────
  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Money Man'),
        actions: [
          IconButton(icon: const Icon(Icons.attach_money), onPressed: _showBudgetDialog),
          IconButton(
            icon: const Icon(Icons.show_chart),
            onPressed: () => Navigator.of(context).push(
              MaterialPageRoute(builder: (_) => ChartScreen(transactionBox: _txBox)),
            ),
          ),
          IconButton(
            icon: const Icon(Icons.task_alt),
            onPressed: () => Navigator.of(context).push(
              MaterialPageRoute(
                builder: (_) => TodoScreen(todoBox: _todoBox, onComplete: _addTransaction),
              ),
            ),
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton(
        onPressed: _showAddTxSheet,
        child: const Icon(Icons.add),
      ),
      body: ValueListenableBuilder(
        valueListenable: _txBox.listenable(),
        builder: (context, Box<Transaction> box, _) {
          final now = DateTime.now();
          final txs = box.values.toList()..sort((a, b) => a.date.compareTo(b.date));

          // ───── Filter list ─────
          final visible = txs.where((tx) {
            final d = tx.date;
            switch (_selectedPeriod) {
              case TimePeriod.today:
                return d.year == now.year && d.month == now.month && d.day == now.day;
              case TimePeriod.week:
                return d.isAfter(now.subtract(const Duration(days: 6)));
              case TimePeriod.month:
                return d.year == now.year && d.month == now.month;
            }
          }).toList();

          // ───── Budget math ─────
          final monthlySpent = txs
              .where((tx) => tx.date.year == now.year && tx.date.month == now.month)
              .fold<double>(0, (sum, tx) => sum + tx.amount);
          final budget = _settingsBox.get('monthlyBudget', defaultValue: 0.0)!;
          final remaining = budget - monthlySpent;

          // ───── Build grouped list ─────
          final yesterday = now.subtract(const Duration(days: 1));
          DateTime? currentDate;
          final listWidgets = <Widget>[];

          for (final tx in visible) {
            final d = DateTime(tx.date.year, tx.date.month, tx.date.day);
            if (currentDate == null || d != currentDate) {
              currentDate = d;
              String header;
              if (d == DateTime(now.year, now.month, now.day)) {
                header = 'Today';
              } else if (d == DateTime(yesterday.year, yesterday.month, yesterday.day)) {
                header = 'Yesterday';
              } else {
                header = DateFormat('yyyy-MM-dd').format(d);
              }
              listWidgets
                ..add(Padding(
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  child: Text(header, style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
                ))
                ..add(const Divider());
            }
            listWidgets.add(Card(
              margin: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
              child: ListTile(
                leading: CircleAvatar(
                  radius: 30,
                  child: Padding(
                    padding: const EdgeInsets.all(6),
                    child: FittedBox(child: Text('₹${tx.amount}')),
                  ),
                ),
                title: Text(tx.title, style: const TextStyle(fontWeight: FontWeight.bold)),
                subtitle: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(tx.tag, style: const TextStyle(color: Colors.grey)),
                    Text(DateFormat('yyyy-MM-dd').format(tx.date)),
                  ],
                ),
                trailing: IconButton(
                  icon: const Icon(Icons.delete, color: Colors.red),
                  onPressed: () => _deleteTransaction(tx.id),
                ),
              ),
            ));
          }

          return Column(
            children: [
              // period chips
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 8),
                child: Wrap(
                  spacing: 4,
                  children: TimePeriod.values.map((p) {
                    final label = p == TimePeriod.today
                        ? 'Day'
                        : p == TimePeriod.week
                            ? 'Week'
                            : 'Month';
                    return ChoiceChip(
                      label: Text(label),
                      selected: _selectedPeriod == p,
                      onSelected: (_) => setState(() => _selectedPeriod = p),
                    );
                  }).toList(),
                ),
              ),
              // budget card
              Card(
                elevation: 5,
                margin: const EdgeInsets.all(10),
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Text(
                    'Budget: ₹${budget.toStringAsFixed(0)}   •   Spent: ₹${monthlySpent.toStringAsFixed(0)}   •   Remaining: ₹${remaining.toStringAsFixed(0)}',
                    style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
                  ),
                ),
              ),
              // list
              Expanded(
                child: visible.isEmpty
                    ? const Center(child: Text('No transactions for this period'))
                    : ListView(children: listWidgets),
              ),
            ],
          );
        },
      ),
    );
  }
}
