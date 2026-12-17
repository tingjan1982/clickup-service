[![ClickUp Service Workflow](https://github.com/tingjan1982/clickup-service/actions/workflows/docker-image.yml/badge.svg?branch=main)](https://github.com/tingjan1982/clickup-service/actions/workflows/docker-image.yml)

## Credit transaction classification

Credit imports write `Entity | Date | Description | Transaction Type | Amount` to
`'Credit Transactions'!A:E`. The sheet must have Transaction Type in D and Amount
in E before running this version. When upgrading a four-column sheet, insert a
column before Amount; do not overwrite the old amounts with classification labels.

Types are `Loan`, `Recurring`, `One Off`, `Transfer`, `Refund`, and `Unclassified`.
The bundled configuration classifies descriptions containing `rent` as Recurring
for every entity, ignoring case. Other unmatched receipts are Unclassified and
can be classified manually in the sheet.
Transfer narratives are imported like other credits; configure explicit rules
to assign them the Transfer type.

Configure explicit narrative rules in application YAML. This is an example only;
replace the narrative and entity with verified values for your own transactions:

```yaml
credit-transactions:
  classification:
    rules:
      - description-contains: "rent"
        type: RECURRING
      - description-contains: "KNOWN LENDER REFERENCE"
        entity: "CF"
        type: LOAN
```

`description-contains` is required and matches a literal substring ignoring case.
Omit `entity` for a global rule; provide it to restrict a rule to that entity
(case-insensitive). The import maps bank accounts to entity
labels, so classification rules use the entity rather than the raw account number.
Matches are literal substrings: `rent` also matches `MotelRent` and `rental`.
If an external configuration overrides the rules list, include the global rent
rule in that list too; Spring replaces configured lists rather than merging them.
Supported config values are `LOAN`, `RECURRING`, `ONE_OFF`, `TRANSFER`, and `REFUND`.
Blank match fields and rules assigning `UNCLASSIFIED` fail at startup.
Loan, Transfer, and Refund take precedence over Recurring/One Off. Multiple
matching rules for the same type agree; conflicting specific types (or conflicting
frequency labels without a specific type) produce Unclassified. No classification
is inferred from amounts or repeated narratives alone.

Imports currently append new records. They do not backfill existing rows or
implement upsert, and repeated imports can still create duplicates. Existing
manual classifications are not overwritten by the append operation. When upsert
is added, Transaction Type must remain outside the identity key and existing
manual classifications must be preserved.

To classify existing sheet rows, call
`creditTransactionService.reclassifyExistingTransactions()`. This processes blank
or Unclassified types and preserves all other assigned types. To re-run the rules
for every existing record, call
`creditTransactionService.reclassifyExistingTransactions(overwriteExisting = true)`;
this also replaces manual types and resets unmatched/conflicting types to Unclassified.
Both modes return the number of changed rows and write only changed Transaction Type
cells (column D), starting below the header. Rows without an entity are skipped.
Updates are performed per row; if a request fails, earlier updates remain applied
and the exception propagates. Rerunning skips cells already containing the result.
