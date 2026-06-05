import 'package:flutter/material.dart';
import 'package:hive/hive.dart';
import 'package:hive_flutter/hive_flutter.dart';
import 'package:moneyman/models/todo.dart';

/// Holds the data you pass back to create a Transaction
class TxData {
  final double amount;
  final DateTime date;
  final String tag;
  TxData(this.amount, this.date, this.tag);
}

class TodoScreen extends StatefulWidget {
  final Box<Todo> todoBox;
  final void Function(String, double, DateTime, String) onComplete;
  const TodoScreen({
    Key? key,
    required this.todoBox,
    required this.onComplete,
  }) : super(key: key);

  @override
  State<TodoScreen> createState() => _TodoScreenState();
}

class _TodoScreenState extends State<TodoScreen> {
  final _taskCtrl = TextEditingController();

  Future<void> _promptTx(String title) async {
    final tx = await showModalBottomSheet<TxData>(
      context: context,
      isScrollControlled: true,
      builder: (_) => Padding(
        padding:
            EdgeInsets.only(bottom: MediaQuery.of(context).viewInsets.bottom),
        child: _TransactionPrompt(todoTitle: title),
      ),
    );
    if (tx != null) {
      widget.onComplete(title, tx.amount, tx.date, tx.tag);
    }
  }

  void _toggleTodo(Todo item, bool? checked) async {
    if (checked == true) {
      await _promptTx(item.title);
      item.isDone = true;
    } else {
      item.isDone = false;
    }
    await item.save();
  }

  void _addTodo() {
    final t = _taskCtrl.text.trim();
    if (t.isEmpty) return;
    widget.todoBox.add(Todo(id: DateTime.now().toString(), title: t));
    _taskCtrl.clear();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('To-Do List')),
      body: ValueListenableBuilder<Box<Todo>>(
        valueListenable: widget.todoBox.listenable(),
        builder: (_, box, __) {
          final unfinished = box.values.where((t) => !t.isDone).toList();
          final done = box.values.where((t) => t.isDone).toList();

          Widget buildTile(Todo item) => ListTile(
                leading: Checkbox(
                  value: item.isDone,
                  onChanged: (v) => _toggleTodo(item, v),
                ),
                title: Text(
                  item.title,
                  style: TextStyle(
                      decoration:
                          item.isDone ? TextDecoration.lineThrough : null),
                ),
                trailing: IconButton(
                  icon: const Icon(Icons.delete),
                  onPressed: () => widget.todoBox.delete(item.key),
                ),
              );

          return Column(
            children: [
              Padding(
                padding: const EdgeInsets.all(8),
                child: Row(
                  children: [
                    Expanded(
                      child: TextField(
                        controller: _taskCtrl,
                        decoration:
                            const InputDecoration(labelText: 'New Task'),
                      ),
                    ),
                    IconButton(
                        onPressed: _addTodo, icon: const Icon(Icons.add))
                  ],
                ),
              ),
              Expanded(
                child: ListView(
                  children: [
                    if (unfinished.isEmpty)
                      const ListTile(
                          title: Text('No active tasks',
                              style: TextStyle(color: Colors.grey))),
                    ...unfinished.map(buildTile),
                    if (done.isNotEmpty) ...[
                      const Padding(
                        padding:
                            EdgeInsets.symmetric(vertical: 8, horizontal: 16),
                        child: Text('Completed',
                            style: TextStyle(
                                fontSize: 16, fontWeight: FontWeight.bold)),
                      ),
                      ...done.map(buildTile),
                    ],
                  ],
                ),
              ),
            ],
          );
        },
      ),
    );
  }
}

/// Bottom-sheet to capture amount / tag / date
class _TransactionPrompt extends StatefulWidget {
  final String todoTitle;
  const _TransactionPrompt({Key? key, required this.todoTitle})
      : super(key: key);

  @override
  State<_TransactionPrompt> createState() => _TransactionPromptState();
}

class _TransactionPromptState extends State<_TransactionPrompt> {
  final _amtCtrl = TextEditingController();
  final _tagCtrl = TextEditingController();
  bool _useToday = true;
  DateTime? _picked;

  void _pickDate() async {
    final d = await showDatePicker(
      context: context,
      initialDate: DateTime.now(),
      firstDate: DateTime(2020),
      lastDate: DateTime.now(),
    );
    if (d != null) setState(() => _picked = d);
  }

  void _submit() {
    final amt = double.tryParse(_amtCtrl.text) ?? 0;
    final tag = _tagCtrl.text.trim();
    final date = _useToday ? DateTime.now() : _picked;
    if (amt <= 0 || tag.isEmpty || date == null) return;
    Navigator.of(context).pop(TxData(amt, date, tag));
  }

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.end,
          children: [
            Text('Add transaction for “${widget.todoTitle}”',
                style: const TextStyle(fontWeight: FontWeight.bold)),
            TextField(
              controller: _amtCtrl,
              decoration: const InputDecoration(labelText: 'Amount'),
              keyboardType:
                  const TextInputType.numberWithOptions(decimal: true),
            ),
            TextField(
              controller: _tagCtrl,
              decoration: const InputDecoration(labelText: 'Tag'),
            ),
            CheckboxListTile(
              contentPadding: EdgeInsets.zero,
              title: const Text('Use today’s date'),
              value: _useToday,
              onChanged: (v) => setState(() => _useToday = v!),
            ),
            if (!_useToday)
              Row(
                children: [
                  Expanded(
                    child: Text(_picked == null
                        ? 'No date chosen'
                        : 'Date: ${_picked!.toLocal().toString().split(' ')[0]}'),
                  ),
                  TextButton(onPressed: _pickDate, child: const Text('Choose'))
                ],
              ),
            ElevatedButton(onPressed: _submit, child: const Text('Submit')),
          ],
        ),
      ),
    );
  }
}
