import 'package:flutter/material.dart';
import 'package:intl/intl.dart';

class NewTransaction extends StatefulWidget {
  final void Function(String, double, DateTime, String) addTx;

  NewTransaction({required this.addTx});

  @override
  State<NewTransaction> createState() => _NewTransactionState();
}

class _NewTransactionState extends State<NewTransaction> {
  final _titleController = TextEditingController();
  final _amountController = TextEditingController();
  final _tagController = TextEditingController();
  DateTime? _selectedDate;
  bool _isToday = false;

  void _presentDatePicker() {
    if (_isToday) return;
    showDatePicker(
      context: context,
      initialDate: DateTime.now(),
      firstDate: DateTime(2020),
      lastDate: DateTime.now(),
    ).then((pickedDate) {
      if (pickedDate == null) return;
      setState(() {
        _selectedDate = pickedDate;
      });
    });
  }

  void _submitData() {
    final title = _titleController.text.trim();
    final amount = double.tryParse(_amountController.text) ?? 0;
    final tag = _tagController.text.trim();
    final date = _isToday ? DateTime.now() : _selectedDate;

    if (title.isEmpty || amount <= 0 || date == null || tag.isEmpty) return;

    widget.addTx(title, amount, date, tag);
    Navigator.of(context).pop();
  }

  @override
  Widget build(BuildContext context) {
    return Card(
      elevation: 5,
      child: Padding(
        padding:
            EdgeInsets.only(bottom: MediaQuery.of(context).viewInsets.bottom),
        child: SingleChildScrollView(
          padding: EdgeInsets.all(10),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.end,
            children: [
              TextField(
                decoration: InputDecoration(labelText: 'Title'),
                controller: _titleController,
              ),
              TextField(
                decoration: InputDecoration(labelText: 'Amount'),
                controller: _amountController,
                keyboardType:
                    TextInputType.numberWithOptions(decimal: true),
              ),
              TextField(
                decoration: InputDecoration(labelText: 'Tag'),
                controller: _tagController,
              ),

              // Today checkbox
              CheckboxListTile(
                title: Text('Use Today’s Date'),
                value: _isToday,
                onChanged: (val) {
                  setState(() {
                    _isToday = val ?? false;
                    if (_isToday) {
                      _selectedDate = DateTime.now();
                    }
                  });
                },
              ),

              // Date picker row
              Row(
                children: [
                  Expanded(
                    child: Text(
                      _selectedDate == null
                          ? 'No Date Chosen!'
                          : 'Date: ${DateFormat.yMd().format(_selectedDate!)}',
                    ),
                  ),
                  TextButton(
                    onPressed: _presentDatePicker,
                    child: Text('Choose Date'),
                  ),
                ],
              ),

              ElevatedButton(
                onPressed: _submitData,
                child: Text('Add Transaction'),
              )
            ],
          ),
        ),
      ),
    );
  }
}