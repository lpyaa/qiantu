"""Backward-compatible exports for bookkeeping request routing."""

from ...accounting_semantics import (  # noqa: F401
    allows_multiple_accounting_entries,
    single_accounting_arguments_for_request,
)

__all__ = [
    "allows_multiple_accounting_entries",
    "single_accounting_arguments_for_request",
]
