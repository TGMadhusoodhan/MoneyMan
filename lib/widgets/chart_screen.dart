import 'package:flutter/material.dart';
import 'package:hive/hive.dart';
import 'package:moneyman/models/transaction.dart';
import 'transaction_chart.dart';

/// A separate page to display the weekly spending chart.
class ChartScreen extends StatelessWidget {
  final Box<Transaction> transactionBox;

  const ChartScreen({
    Key? key,
    required this.transactionBox,
  }) : super(key: key);

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text('Spending Chart'),
      ),
      body: TransactionChart(transactionBox),
    );
  }
}
